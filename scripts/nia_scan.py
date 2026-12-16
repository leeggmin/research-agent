"""Independent NIA bid scanner for the direct-call comparison (no LLM).

Ports the candidate rules of the Java agent (NiaBidParser, BidMatcher,
BidRecommendationService.scan, HwpxTextExtractor) so the direct path collects
its own candidate list instead of reusing the agent's scan snapshot.
"""

import io
import re
import time
import zipfile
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
    return f"{re.sub(r'\s+', '', match.group(1))} {match.group(2).strip()}" if match else None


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


def documents(notice_detail):
    """Download and extract every HWPX attachment (the agent can read only HWPX too)."""
    docs = []
    for attachment in notice_detail["attachments"]:
        entry = {"fileNo": attachment["fileNo"], "name": attachment["name"], "url": attachment["url"]}
        if not attachment["name"].lower().endswith(".hwpx"):
            docs.append({**entry, "chars": 0, "unsupported": "not .hwpx", "text": ""})
            continue
        try:
            time.sleep(REQUEST_INTERVAL)
            response = session.get(attachment["url"], timeout=60)
            response.raise_for_status()
            data = response.content[:MAX_DOWNLOAD_BYTES + 1]
            if len(data) > MAX_DOWNLOAD_BYTES:
                raise ValueError("too large")
            text = hwpx_text(data)
            docs.append({**entry, "chars": len(text), "bytes": len(data), "text": text})
        except (requests.RequestException, ValueError, zipfile.BadZipFile, ET.ParseError) as error:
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
