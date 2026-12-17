"""Independent NIA bid scanner for the direct-call comparison (no LLM).

Ports the candidate rules of the Java agent (NiaBidParser, BidMatcher,
BidRecommendationService.scan, HwpxTextExtractor, HwpTextExtractor) so the direct path collects
its own candidate list and documents instead of reusing the agent's snapshot.
Legacy HWP attachments need olefile (pip install olefile).
"""

import io
import re
import time
import zipfile
import zlib
import xml.etree.ElementTree as ET
from datetime import date, datetime, timedelta, timezone

import requests
from bs4 import BeautifulSoup, NavigableString, Tag

BASE_URL = "https://www.nia.or.kr"
BOARD_ID = "78336"
KST = timezone(timedelta(hours=9))
MAX_SCAN_PAGES = 10
MAX_OVERVIEW_CHARS = 3000
MAX_DOCUMENT_CHARS = 300_000
MAX_DOWNLOAD_BYTES = 31_457_280
REQUEST_INTERVAL = 0.3
USER_AGENT = "SpringAIResearchAgent/0.1"

VIEW_CALL = re.compile(r"doBbsFView\('(\d+)'\s*,\s*'(\d+)'")
DATE = re.compile(r"\d{4}\.\d{2}\.\d{2}")
PAGES = re.compile(r"(\d+)\s*페이지\s*/\s*(\d+)\s*페이지")
NEXT_SECTION = re.compile(r"^\s*2\s*\.", re.M)
DOW = r"(?:\(\s*[월화수목금토일]\s*\))?"
DEADLINE = re.compile(
    r"마감\s*일시[^0-9\n]{0,20}(\d{4})\s*[/.\-]\s*(\d{1,2})\s*[/.\-]\s*(\d{1,2})\.?\s*" + DOW
    + r"\s*(?:(\d{1,2})\s*:\s*(\d{2}))?")
RANGE = re.compile(
    r"(\d{4})\s*\.\s*(\d{1,2})\s*\.\s*(\d{1,2})\.?\s*" + DOW + r"\s*(?:(\d{1,2}):(\d{2}))?"
    r"[\s/]*~\s*(?:(\d{4})\s*\.\s*)?(\d{1,2})\s*\.\s*(\d{1,2})\.?\s*" + DOW
    + r"\s*(?:(\d{1,2}):(\d{2}))?\s*(까지)?")
BUDGET = re.compile(
    r"(사\s*업\s*금\s*액|사\s*업\s*예\s*산|추\s*정\s*가\s*격)[^0-9\n]{0,10}([\d,]+\s*원[^\n|]{0,20})")
BLOCKS = {"br", "p", "div", "tr", "li", "h1", "h2", "h3", "h4", "h5", "h6", "table"}

session = requests.Session()
session.headers["User-Agent"] = USER_AGENT


def view_url(bc_idx):
    return f"{BASE_URL}/site/nia_kor/ex/bbs/View.do?cbIdx={BOARD_ID}&bcIdx={bc_idx}&parentSeq={bc_idx}"


def first_date(elements):
    for element in elements:
        match = DATE.search(element.get_text())
        if match:
            return datetime.strptime(match.group(), "%Y.%m.%d").date()
    return None


def list_page(page):
    response = session.post(f"{BASE_URL}/site/nia_kor/ex/bbs/List.do?cbIdx={BOARD_ID}",
                            data={"pageIndex": str(page), "searchKey": "", "orderbyDiv": "date"}, timeout=30)
    response.raise_for_status()
    doc = BeautifulSoup(response.text, "html.parser")
    notices = []
    for link in doc.select("div.board_type01 li > a[onclick]"):
        match = VIEW_CALL.search(link.get("onclick", ""))
        subject = link.select_one("span.subject")
        if not match or subject is None:
            continue
        own = "".join(c for c in subject.children if isinstance(c, NavigableString)).strip()
        notices.append({"bcIdx": match.group(2), "title": re.sub(r"\s+", " ", own),
                        "postedDate": first_date(link.select("span.src em")), "url": view_url(match.group(2))})
    total_pages = 1
    search_num = doc.select_one(".search_num")
    if search_num is not None:
        pages = PAGES.search(search_num.get_text(" "))
        if pages:
            total_pages = int(pages.group(2))
    return notices, total_pages


def to_plain_text(root):
    parts = []

    def walk(node):
        if isinstance(node, NavigableString):
            if type(node) is NavigableString:
                parts.append(re.sub(r"\s+", " ", str(node)))
            return
        if not isinstance(node, Tag):
            return
        name = node.name.lower()
        if name in BLOCKS:
            parts.append("\n")
        for child in node.children:
            walk(child)
        if name in ("td", "th"):
            parts.append(" | ")
        elif name in BLOCKS:
            parts.append("\n")

    for child in root.children:
        walk(child)
    lines = []
    for line in "".join(parts).split("\n"):
        cleaned = re.sub(r"\s+", " ", line.replace(" ", " ")).strip()
        cleaned = re.sub(r"(\s*\|)+$", "", re.sub(r"^(\|\s*)+", "", cleaned)).strip()
        if cleaned and not re.fullmatch(r"-{10,}", cleaned):
            lines.append(cleaned)
    return "\n".join(lines).strip()


def detail(bc_idx):
    response = session.get(view_url(bc_idx), timeout=30)
    response.raise_for_status()
    doc = BeautifulSoup(response.text, "html.parser")
    title = doc.select_one(".tit_area")
    if title is None:
        raise ValueError(f"unrecognised detail page bcIdx={bc_idx}")
    attachments = []
    for a in doc.select(".fileNew_area .file_nm a[href*='Download.do']"):
        match = re.search(r"fileNo=(\d{1,3})", a.get("href", ""))
        if match:
            href = a["href"]
            url = href if href.startswith("http") else BASE_URL + href
            attachments.append({"fileNo": match.group(1), "name": a.get_text().strip(), "url": url})
    body = doc.select_one(".con_area")
    return {"bcIdx": bc_idx, "title": title.get_text(" ").strip(), "url": view_url(bc_idx),
            "body": "" if body is None else to_plain_text(body), "attachments": attachments}


def overview(body):
    match = NEXT_SECTION.search(body)
    end = match.start() if match else len(body)
    return body[:min(end, MAX_OVERVIEW_CHARS)]


def _dt(year, month, day, hour, minute):
    try:
        return datetime(int(year), int(month), int(day), 23 if hour is None else int(hour),
                        59 if minute is None else int(minute))
    except (TypeError, ValueError):
        return None


def deadline(body):
    match = DEADLINE.search(body)
    if match:
        return _dt(*match.group(1, 2, 3, 4, 5))
    last = None
    for r in RANGE.finditer(overview(body)):
        start_year, start_month, end_month = int(r.group(1)), int(r.group(2)), int(r.group(7))
        year = r.group(6) or str(start_year + 1 if end_month < start_month else start_year)
        end = _dt(year, r.group(7), r.group(8), r.group(9), r.group(10))
        if end is not None and r.group(11):
            return end
        last = end or last
    return last


def budget(body):
    match = BUDGET.search(body)
    if not match:
        return None
    label = re.sub(r"\s+", "", match.group(1))
    return f"{label} {match.group(2).strip()}"


def match(notice_detail, profile):
    target = (notice_detail["title"] + "\n" + overview(notice_detail["body"])).lower()
    if any(k.lower() in target for k in profile["exclude"]):
        return None
    matched = [k for k in profile["include"] if k.lower() in target]
    if not matched:
        return None
    return {"matchedKeywords": matched, "deadline": deadline(notice_detail["body"]),
            "budget": budget(notice_detail["body"])}


def scan(profile, scan_days=30, now=None):
    """Same candidate rule as BidRecommendationService.scan: recent, not excluded, keyword hit, open."""
    now = now or datetime.now(KST).replace(tzinfo=None)
    since = now.date() - timedelta(days=scan_days)
    candidates, log = [], {"pagesRead": 0, "noticesSeen": 0, "detailsFetched": 0, "excludedByTitle": 0}
    first = True
    for page in range(1, MAX_SCAN_PAGES + 1):
        notices, total_pages = list_page(page)
        log["pagesRead"] += 1
        reached_older = False
        for notice in notices:
            log["noticesSeen"] += 1
            posted = notice["postedDate"]
            if posted is None or posted < since:
                reached_older = True
                continue
            if any(k.lower() in notice["title"].lower() for k in profile["exclude"]):
                log["excludedByTitle"] += 1
                continue
            if not first:
                time.sleep(REQUEST_INTERVAL)
            first = False
            try:
                d = detail(notice["bcIdx"])
            except (requests.RequestException, ValueError) as error:
                print(f"detail failed {notice['bcIdx']}: {error}", flush=True)
                continue
            log["detailsFetched"] += 1
            m = match(d, profile)
            if m and (m["deadline"] is None or m["deadline"] > now):
                candidates.append({**notice, "postedDate": posted.isoformat(),
                                   "deadline": m["deadline"].isoformat() if m["deadline"] else None,
                                   "budget": m["budget"], "matchedKeywords": m["matchedKeywords"], "detail": d})
        if reached_older or page >= total_pages:
            break
    return candidates, log


def hwpx_text(data, max_chars=MAX_DOCUMENT_CHARS):
    sections = {}
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for name in archive.namelist():
            m = re.fullmatch(r"Contents/section(\d+)\.xml", name)
            if m:
                sections[int(m.group(1))] = archive.read(name)
    if not sections:
        raise ValueError("no Contents/section*.xml")
    out = []

    def local(tag):
        return tag.rsplit("}", 1)[-1]

    def last_char():
        return out[-1][-1] if out and out[-1] else ""

    def walk(element, in_t):
        name = local(element.tag)
        if name == "tab":
            out.append(" ")
        elif name == "lineBreak":
            out.append("\n")
        inside = in_t or name == "t"
        if inside and element.text:
            out.append(element.text)
        for child in element:
            walk(child, inside)
            if inside and child.tail:
                out.append(child.tail)
        if name == "p" and out and last_char() != "\n":
            out.append("\n")

    for key in sorted(sections):
        walk(ET.fromstring(sections[key]), False)
        if sum(len(p) for p in out) >= max_chars:
            break
    return "".join(out)[:max_chars].strip()


# ---------------------------------------------------------------- 구형 HWP (5.0, OLE 복합 문서)
# 앱의 HwpTextExtractor(hwplib)와 같은 모양으로 뽑는다: 문단과 표 칸마다 한 줄, 표는 글자 속 자리에 끼워 넣는다.
# 파일 구조는 한컴이 공개한 "한글 문서 파일 형식 5.0"을 따른다. OLE 해석에는 olefile을 쓴다(pip install olefile).

OLE_SIGNATURE = b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1"
ZIP_SIGNATURE = b"PK\x03\x04"
TAG_PARA_HEADER, TAG_PARA_TEXT, TAG_CTRL_HEADER = 66, 67, 71
CHAR_CONTROLS = {0, 10, 13} | set(range(24, 32))  # 1 글자 크기. 나머지 0~31은 8 글자 크기(인라인·확장 컨트롤)
EXTENDED_CONTROLS = {1, 2, 3, 11, 12, 14, 15, 16, 17, 18, 21, 22, 23}  # 컨트롤 목록(CTRL_HEADER)과 하나씩 짝을 이룸
MAX_SECTION_BYTES = 64 * 1024 * 1024


def hwp_text(data, max_chars=MAX_DOCUMENT_CHARS):
    try:
        import olefile
    except ImportError as error:
        raise ValueError("구형 HWP를 읽으려면 olefile이 필요합니다 (pip install olefile)") from error
    try:
        ole = olefile.OleFileIO(io.BytesIO(data))
    except OSError as error:
        raise ValueError(f"HWP 문서를 열 수 없습니다: {error}") from error
    with ole:
        if not ole.exists("FileHeader"):
            raise ValueError("HWP 문서가 아닙니다 (FileHeader 없음)")
        header = ole.openstream("FileHeader").read()
        props = int.from_bytes(header[36:40], "little")
        if props & 0b10:
            raise ValueError("암호가 걸린 HWP 문서라 읽을 수 없습니다")
        if props & 0b10000:
            raise ValueError("DRM이 적용된 HWP 문서라 읽을 수 없습니다")
        compressed = bool(props & 0b1)
        sections = sorted((int(e[1][7:]), e) for e in ole.listdir()
                          if len(e) == 2 and e[0] == "BodyText" and re.fullmatch(r"Section\d+", e[1]))
        if not sections:
            reason = "배포용 문서라 " if props & 0b100 else ""
            raise ValueError(f"HWP 문서에서 본문을 찾을 수 없습니다 ({reason}BodyText 없음)")
        out = []
        for _, entry in sections:
            raw = ole.openstream(entry).read()
            if compressed:
                inflater = zlib.decompressobj(-15)
                raw = inflater.decompress(raw, MAX_SECTION_BYTES + 1)
                if len(raw) > MAX_SECTION_BYTES:
                    raise ValueError("HWP 본문이 처리 가능한 크기를 초과합니다")
            records = _records(raw)
            levels = [lv for tag, lv, _ in records if tag == TAG_PARA_HEADER]
            if levels:
                _paragraphs(records, 0, len(records), min(levels), out)
            if sum(len(p) for p in out) >= max_chars:
                break
    text = "".join(out)[:max_chars].strip()
    if not text:
        raise ValueError("HWP 문서에서 본문 글자를 찾을 수 없습니다")
    return text


def _records(raw):
    records, pos = [], 0
    while pos + 4 <= len(raw):
        head = int.from_bytes(raw[pos:pos + 4], "little")
        pos += 4
        tag, level, size = head & 0x3FF, (head >> 10) & 0x3FF, (head >> 20) & 0xFFF
        if size == 0xFFF:
            size = int.from_bytes(raw[pos:pos + 4], "little")
            pos += 4
        records.append((tag, level, raw[pos:pos + size]))
        pos += size
    return records


def _new_line(out):
    if out and not out[-1].endswith("\n"):
        out.append("\n")


def _paragraphs(records, lo, hi, level, out):
    i = lo
    while i < hi:
        tag, lv, _ = records[i]
        if tag == TAG_PARA_HEADER and lv == level:
            j = i + 1
            while j < hi and records[j][1] > level:
                j += 1
            _paragraph(records, i, j, level, out)
            i = j
        else:
            i += 1


def _paragraph(records, start, end, level, out):
    text, controls, k = b"", [], start + 1
    while k < end:
        tag, lv, data = records[k]
        if lv == level + 1 and tag == TAG_PARA_TEXT:
            text = data
        if lv == level + 1 and tag == TAG_CTRL_HEADER:
            m = k + 1
            while m < end and records[m][1] > level + 1:
                m += 1
            controls.append((k, m))
            k = m
            continue
        k += 1
    pending, pos, ci = bytearray(), 0, 0

    def flush():
        if pending:
            out.append(pending.decode("utf-16-le", errors="replace"))
            pending.clear()

    while pos + 2 <= len(text):
        code = int.from_bytes(text[pos:pos + 2], "little")
        if code >= 32:
            pending += text[pos:pos + 2]
            pos += 2
            continue
        flush()
        if code in CHAR_CONTROLS:
            if code == 10:
                _new_line(out)
            elif code in (30, 31):
                out.append(" ")
            pos += 2
            continue
        if code == 9:
            out.append(" ")
        elif code in EXTENDED_CONTROLS and ci < len(controls):
            _control(records, *controls[ci], out)
            ci += 1
        pos += 16
    flush()
    _new_line(out)


def _control(records, start, end, out):
    levels = [lv for tag, lv, _ in records[start + 1:end] if tag == TAG_PARA_HEADER]
    if not levels:
        return
    kind = records[start][2][:4][::-1]
    if kind == b"tbl ":
        _new_line(out)
        _paragraphs(records, start + 1, end, min(levels), out)
        return
    inner = []
    _paragraphs(records, start + 1, end, min(levels), inner)
    value = "".join(inner).strip()
    if value:
        _new_line(out)
        out.append(value)
        _new_line(out)


def attachment_text(data, max_chars=MAX_DOCUMENT_CHARS):
    """확장자가 아니라 내용으로 형식을 고른다 (확장자가 .hwpx인 구형 HWP도 있다). 앱의 BidDocumentService와 같은 규칙."""
    if data.startswith(OLE_SIGNATURE):
        return hwp_text(data, max_chars)
    if data.startswith(ZIP_SIGNATURE):
        return hwpx_text(data, max_chars)
    if data.startswith(b"%PDF"):
        raise ValueError("PDF 형식이라 읽을 수 없습니다")
    raise ValueError("HWP·HWPX 형식이 아니라 읽을 수 없습니다")


def is_supported(name):
    return name.lower().endswith((".hwp", ".hwpx"))


def documents(notice_detail):
    """Download and extract every HWP/HWPX attachment (the same formats the agent reads)."""
    docs = []
    for attachment in notice_detail["attachments"]:
        entry = {"fileNo": attachment["fileNo"], "name": attachment["name"], "url": attachment["url"]}
        if not is_supported(attachment["name"]):
            docs.append({**entry, "chars": 0, "unsupported": "HWP·HWPX 외 형식", "text": ""})
            continue
        try:
            time.sleep(REQUEST_INTERVAL)
            response = session.get(attachment["url"], timeout=60)
            response.raise_for_status()
            data = response.content[:MAX_DOWNLOAD_BYTES + 1]
            if len(data) > MAX_DOWNLOAD_BYTES:
                raise ValueError("too large")
            text = attachment_text(data)
            docs.append({**entry, "chars": len(text), "bytes": len(data), "text": text})
        except (requests.RequestException, ValueError, zipfile.BadZipFile, ET.ParseError, zlib.error) as error:
            docs.append({**entry, "chars": 0, "unsupported": f"{type(error).__name__}: {error}", "text": ""})
    return docs


if __name__ == "__main__":
    import json
    profile = {"include": ["AI", "인공지능", "SaaS", "플랫폼", "클라우드", "웹", "웹개발"],
               "exclude": ["임차", "복합기", "인쇄", "홍보"]}
    started = time.perf_counter()
    found, info = scan(profile)
    print(json.dumps({"seconds": round(time.perf_counter() - started, 1), "log": info,
                      "candidates": [{k: c[k] for k in ("bcIdx", "title", "deadline", "budget", "matchedKeywords")}
                                     for c in found]}, ensure_ascii=False, indent=2))
