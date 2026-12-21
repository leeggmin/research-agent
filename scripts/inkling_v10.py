"""v10: 사람이 채팅으로 묻는 방식의 직접 호출과 8081 앱의 에이전트를 비교한다. 입찰 추천과 기술 조사 두 작업.

직접 호출은 사람이 자료를 붙여 한 번 묻는 방식이다.
  - 요청 1회(입찰은 공고마다). 시스템 메시지, max_tokens, 샘플링 설정 없이 사용자 메시지 하나만 보낸다.
  - 메시지는 자료를 먼저, 요청 문장을 마지막에 둔다. 답은 받은 그대로 저장한다.
  - 모델은 웹을 읽지 못하므로 자료는 스크립트가 미리 받아 글자로 바꾼다(사람이 페이지를 열어 붙이는 일).

입찰 추천 (공고마다)
  자료: 공고 페이지 본문 + 첨부(HWP·HWPX). 입력 크기 정책은 사람이 정한다.
    full        본문 전체 + 읽을 수 있는 첨부 전체
    agent-size  에이전트(BidEvidenceCollector)와 같은 상한을 앞에서부터 자른 것: 본문 24,000자, 제안요청서·과업지시서
                각 24,000자, 첨부 합계 36,000자, 공고서는 본문이 3,000자 미만일 때만
  답: 에이전트와 같은 8개 절의 Markdown 보고서 + "적합도 판단" 절(적합도·이유·3문장 요약)
기술 조사
  plain  질문만 보낸다 (자료 없음, 모델 지식으로 답함)
  docs   research_sources.json의 공식 문서 7건을 붙여 묻는다
  에이전트: 같은 질문을 8081 /api/research로 보낸다(웹 검색·문서 읽기 도구, TAVILY_API_KEY 필요).

명령:
  check            자료 수집, 요청 생성, 모델 상한(max_model_len)과 요청별 입력 토큰 확인. 여기서 멈춘다.
  bids-direct      입찰 직접 호출 (공고마다 1회)
  bids-agent       8081 추천 실행 (후보 수집 → 공고별 분석 → 적합도)
  research-direct  기술 조사 직접 호출 (plain, docs)
  research-agent   8081 기술 조사 에이전트
  summarize        회차 폴더의 모델 호출별 시간·토큰 (token-breakdown.json)
  research-check   기술 조사 보고서의 관점 포함 여부와 인용 URL 검증
  progress         진행 기록 문서(progress.md)를 다시 만든다
  aggregate        여러 회차의 경로별 표 (aggregate.md, aggregate.json)
반복 측정은 run_inkling_v10.py가 맡는다.
"""

import argparse
import json
import os
import re
import shutil
import statistics
import subprocess
import sys
import time
from collections import defaultdict
from datetime import datetime, timedelta, timezone
from pathlib import Path

import requests
from bs4 import BeautifulSoup

import nia_scan

ROOT = Path(__file__).resolve().parents[1]
MODEL = os.getenv("LOCAL_LLM_MODEL", "inkling-2-mini")
MODEL_URL = os.getenv("LOCAL_LLM_BASE_URL", "http://192.168.200.230:8002/v1").rstrip("/")
SERVER_URL = MODEL_URL[:-3] if MODEL_URL.endswith("/v1") else MODEL_URL
APP = os.getenv("BID_AGENT_URL", "http://127.0.0.1:8081").rstrip("/")
PROXY = os.getenv("INKLING_CAPTURE_PROXY", "http://127.0.0.1:8999").rstrip("/")
KST = timezone(timedelta(hours=9))
# 앱 기본값에 관심 "디지털서비스"(30263을 넣기 위해), 제외 "디지털배움터"(30270을 빼기 위해)를 더했다(2026-12-18). 실행기가 같은 값을 앱 keywords.json으로 넣는다
PROFILE = {"include": ["AI", "인공지능", "SaaS", "플랫폼", "클라우드", "웹", "웹개발", "디지털서비스"],
           "exclude": ["임차", "복합기", "인쇄", "홍보", "디지털배움터"]}
POLICIES = ("full", "agent-size")
RESEARCH_MODES = ("plain", "docs")
SOURCES_FILE = Path(__file__).with_name("research_sources.json")

# BidEvidenceCollector와 같은 값
MAX_BODY_CHARS = 24_000
MAX_DOCUMENT_CHARS = 24_000
MAX_ATTACHMENT_CHARS = 36_000
SHORT_BODY_CHARS = 3_000
TASK_KINDS = ("제안요청서", "과업지시서")

# 출력 여유분: v9 분석 호출의 최대 출력 22,320토큰에 여유를 둔 값
DEFAULT_OUTPUT_RESERVE = 32_000

BID_REQUEST = """위 자료는 NIA(한국지능정보사회진흥원) 입찰공고 하나의 공고 페이지 본문과 첨부파일 내용이야. 이 공고를 검토해 줘.

우리 회사 관심 분야: {include}
제외하는 사업: {exclude}

입찰 참여를 검토하는 담당자가 원문을 다 읽지 않아도 판단할 수 있게, 아래 순서의 절로 Markdown 보고서를 써 줘.

## 한눈에 보기
입찰공고번호, 사업금액, 추정가격, 사업기간, 계약방법, 제출 마감, 개찰·평가, 공동계약, 하도급, 발주 부서를 표로 정리
## 사업 개요
## 주요 과업
요구사항이 있으면 총 개수와 분류별 개수도 적어 줘
## 입찰 참가 자격 요건
업종 등록, 기업 규모 제한, 인증·증명서, 공동수급, 참여 제한을 각각
## 제안서 평가 방법
평가 비율, 협상적격자 기준, 평가 방식
## 제출 서류와 일정
제출 순서(제안서와 가격입찰서 중 무엇을 먼저 내는지), 제출 서류, 일정
## 유의 사항
## 미확인 항목
자료에서 확인하지 못한 항목

각 절 끝에는 근거가 된 문서와 장을 짧게 적어 줘. 금액, 날짜, 업종 코드, 자격 조건, 비율, 제출 순서는 원문 그대로 옮기고, 자료에 없는 내용은 추측하지 말고 "미확인"으로 써 줘.

보고서 맨 끝에는 "## 적합도 판단" 절을 붙여서 아래 세 가지를 써 줘.
- 적합도: 1~5 중 하나
  - 5: 관심 분야가 사업의 핵심 과업이다 (예: AI 플랫폼 구축·운영이 사업의 중심)
  - 4: 핵심 과업의 상당 부분이 관심 분야와 관련 있다
  - 3: 일부 과업이 관심 분야와 관련 있다
  - 2: 관련성이 약하다 (부수적인 시스템 운영 등)
  - 1: 키워드가 사업명이나 개요에 우연히 포함됐을 뿐 관심 분야와 무관하다
- 이유: 1~2문장
- 요약: 정확히 3문장 (1. 사업 내용 2. 사업 규모와 기간 3. 참여 요건 핵심)"""

# v4~v7과 같은 질문(기준일만 실행일). 에이전트와 plain 직접 호출에 그대로 보낸다.
RESEARCH_QUESTION = ("{today} 기준 Spring AI와 LangChain4j의 Java 에이전트 개발 기능을 비교해 줘. "
                     "먼저 웹 검색으로 공식 자료를 찾고 원문을 확인해. 도구 호출, MCP, Spring 통합, 운영 관점에서 "
                     "어떤 상황에 무엇이 적합한지 근거 URL과 함께 한국어로 정리해 줘.")
# docs 직접 호출: 웹 검색 대신 붙인 공식 문서를 쓰라는 점만 다르다.
RESEARCH_DOCS_REQUEST = ("위 자료는 Spring AI와 LangChain4j 공식 문서 {count}건이야. {today} 기준 두 프레임워크의 Java 에이전트 개발 "
                         "기능을 이 문서를 근거로 비교해 줘. 도구 호출, MCP, Spring 통합, 운영 관점에서 어떤 상황에 무엇이 "
                         "적합한지 근거 URL과 함께 한국어로 정리해 줘. 문서에 없는 내용은 확인하지 못했다고 밝혀 줘.")


# ---------------------------------------------------------------- 공통

def save_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding="utf-8")


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def now_utc():
    return datetime.now(timezone.utc).isoformat()


def http(out, name, method, url, payload=None, timeout=30):
    """요청·응답 본문과 시간을 out/<name>.*에 남긴다."""
    raw = None if payload is None else json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    (out / f"{name}.request.json").write_bytes(raw or b"")
    headers = {"Content-Type": "application/json; charset=utf-8",
               "Authorization": "Bearer " + os.getenv("LOCAL_LLM_API_KEY", "local-llm")}
    started_at, start = now_utc(), time.perf_counter()
    response = requests.request(method, url, data=raw, headers=headers, timeout=timeout)
    meta = {"url": url, "method": method, "startedAtUtc": started_at, "finishedAtUtc": now_utc(),
            "durationMs": round((time.perf_counter() - start) * 1000), "statusCode": response.status_code}
    (out / f"{name}.response.json").write_bytes(response.content)
    save_json(out / f"{name}.meta.json", meta)
    response.raise_for_status()
    return response.json(), meta


def label(name):
    requests.post(PROXY + "/control/label", json={"label": name}, timeout=10).raise_for_status()


def answer_of(body):
    choice = (body.get("choices") or [{}])[0]
    return (choice.get("message") or {}).get("content") or "", choice.get("finish_reason")


def kind(file_name):
    """BidTools.kind와 같은 규칙."""
    name = re.sub(r"\s+", "", file_name or "")
    if "제안요청" in name or "RFP" in name.upper():
        return "제안요청서"
    if "과업지시" in name or "과업내용" in name:
        return "과업지시서"
    if "공고" in name:
        return "공고서"
    return "기타 첨부"


def page_text(url):
    """공식 문서 페이지의 본문 글자. 사람이 페이지를 열어 본문을 복사하는 것과 같다."""
    response = nia_scan.session.get(url, timeout=60)
    response.raise_for_status()
    soup = BeautifulSoup(response.content, "html.parser")
    for tag in soup(["script", "style", "nav", "header", "footer", "aside"]):
        tag.decompose()
    node = soup.select_one("article") or soup.select_one("main") or soup.body
    title = soup.title.get_text().strip() if soup.title else url
    return title, re.sub(r"\n\s*\n+", "\n\n", node.get_text("\n")).strip()


# ---------------------------------------------------------------- check

def bid_pieces(policy, notice):
    """정책에 따라 붙일 본문과 (첨부, 붙일 글자) 목록, 붙이지 않은 첨부를 돌려준다."""
    body = notice["body"]
    readable = [d for d in notice["documents"] if d.get("text")]
    if policy == "full":
        return body, [(d, d["text"]) for d in readable], []
    attached, skipped, room = [], [], MAX_ATTACHMENT_CHARS
    for d in sorted(readable, key=lambda x: kind(x["name"]) != "제안요청서"):
        k = kind(d["name"])
        replaces_body = k == "공고서" and len(body.strip()) < SHORT_BODY_CHARS
        if (k not in TASK_KINDS and not replaces_body) or room <= 0:
            skipped.append(d)
            continue
        part = d["text"][:MAX_BODY_CHARS if replaces_body else min(room, MAX_DOCUMENT_CHARS)]
        attached.append((d, part))
        room -= len(part)
    return body[:MAX_BODY_CHARS], attached, skipped


def bid_message(policy, notice):
    body, attached, skipped = bid_pieces(policy, notice)
    out = [f"[공고 페이지] {notice['title']}", notice["url"]]
    if len(body) < len(notice["body"]):
        out.append(f"(공고 본문 전체 {len(notice['body']):,}자 중 앞 {len(body):,}자)")
    out += [body, ""]
    for d, text in attached:
        size = f"전체 {d['chars']:,}자" + (f" 중 앞 {len(text):,}자" if len(text) < d["chars"] else "")
        out += [f"[첨부파일] {d['name']} ({size})", text, ""]
    unread = [f"- {d['name']}: {d.get('unsupported') or '읽을 수 없음'}" for d in notice["documents"] if not d.get("text")]
    unread += [f"- {d['name']}: 분량 제한으로 붙이지 않음" for d in skipped]
    if unread:
        out += ["[붙이지 못한 첨부]", *unread, ""]
    out.append(BID_REQUEST.format(include=", ".join(PROFILE["include"]), exclude=", ".join(PROFILE["exclude"])))
    return "\n".join(out)


def research_messages(today, docs):
    plain = RESEARCH_QUESTION.format(today=today)
    parts = []
    for d in docs:
        parts += [f"[문서] {d['title']} ({d['framework']}, {d['aspect']})", d["url"], d["text"], ""]
    parts.append(RESEARCH_DOCS_REQUEST.format(count=len(docs), today=today))
    return {"plain": plain, "docs": "\n".join(parts)}


def server_limits():
    try:
        models = requests.get(MODEL_URL + "/models", timeout=(5, 15)).json()
        for m in models.get("data", []):
            if m.get("id") == MODEL:
                return {"maxModelLen": m.get("max_model_len"), "source": "/v1/models"}
        return {"maxModelLen": None, "source": f"/v1/models에 {MODEL} 없음"}
    except (requests.RequestException, ValueError) as error:
        return {"maxModelLen": None, "source": f"조회 실패: {type(error).__name__}"}


def estimate_tokens(text):
    """서버에서 세지 못할 때의 추정. 한글은 1자에 약 1토큰(v9 실측), 영문은 약 3.5자에 1토큰으로 본다."""
    ascii_chars = sum(1 for c in text if ord(c) < 128)
    return round((len(text) - ascii_chars) + ascii_chars / 3.5)


def prompt_tokens(payload, server_up):
    """vLLM /tokenize로 채팅 템플릿을 적용한 입력 토큰 수를 받는다. 서버가 안 되면 추정한다."""
    body = {"model": MODEL, "messages": payload["messages"]}
    for url in (SERVER_URL + "/tokenize", MODEL_URL + "/tokenize") if server_up else ():
        try:
            response = requests.post(url, json=body, timeout=(5, 120))
            if response.ok:
                data = response.json()
                return {"tokens": data["count"], "source": "server", "maxModelLen": data.get("max_model_len")}
        except (requests.RequestException, ValueError, KeyError):
            continue
    text = "".join(m["content"] for m in payload["messages"])
    return {"tokens": estimate_tokens(text), "source": "estimate", "maxModelLen": None}


def measure(out, name, content, report, server_up):
    payload = {"model": MODEL, "messages": [{"role": "user", "content": content}]}
    save_json(out / f"request-{name}.json", payload)
    count = prompt_tokens(payload, server_up)
    if count["maxModelLen"] and not report["maxModelLen"]:
        report["maxModelLen"], report["source"] = count["maxModelLen"], "/tokenize"
    return {"chars": len(content), "promptTokens": count["tokens"], "tokenSource": count["source"]}


def check(out, notices_arg, reserve):
    out.mkdir(parents=True, exist_ok=True)
    today = datetime.now(KST).date().isoformat()
    if notices_arg:
        found = [{"bcIdx": b, "detail": nia_scan.detail(b)} for b in notices_arg]
        selection = {"mode": "fixed", "bcIdx": notices_arg}
    else:
        found, log = nia_scan.scan(PROFILE)
        selection = {"mode": "scan", "log": log, "bcIdx": [c["bcIdx"] for c in found]}
    limits = server_limits()
    server_up = not limits["source"].startswith("조회 실패")
    report = {"checkedAtUtc": now_utc(), "today": today, "model": MODEL, "selection": selection,
              "outputReserve": reserve, **limits, "notices": {}, "research": {}}

    for c in found:
        d = c["detail"]
        notice = {**d, "documents": nia_scan.documents(d)}
        bid = d["bcIdx"]
        save_json(out / f"bid-{bid}-evidence.json", notice)
        entry = {"title": d["title"], "url": d["url"], "deadline": c.get("deadline"), "bodyChars": len(d["body"]),
                 "documents": [{k: x.get(k) for k in ("name", "chars", "unsupported")} | {"kind": kind(x["name"])}
                               for x in notice["documents"]], "policies": {}}
        for policy in POLICIES:
            entry["policies"][policy] = measure(out, f"{bid}-{policy}", bid_message(policy, notice), report, server_up)
        report["notices"][bid] = entry

    sources = read_json(SOURCES_FILE)["sources"]
    docs = []
    for s in sources:
        try:
            title, text = page_text(s["url"])
            docs.append({**s, "title": title, "chars": len(text), "text": text})
        except requests.RequestException as error:
            docs.append({**s, "title": s["url"], "chars": 0, "text": "", "error": f"{type(error).__name__}: {error}"})
    save_json(out / "research-docs.json", docs)
    messages = research_messages(today, [d for d in docs if d["text"]])
    (out / "research-question.txt").write_text(messages["plain"], encoding="utf-8")
    for mode in RESEARCH_MODES:
        report["research"][mode] = measure(out, f"research-{mode}", messages[mode], report, server_up)
    report["researchDocs"] = [{k: d.get(k) for k in ("aspect", "framework", "url", "chars", "error")} for d in docs]

    for item in [p for e in report["notices"].values() for p in e["policies"].values()] + list(report["research"].values()):
        item["fits"] = None if not report["maxModelLen"] else item["promptTokens"] + reserve <= report["maxModelLen"]
    save_json(out / "limits.json", report)
    (out / "limits.md").write_text(limits_markdown(report), encoding="utf-8")
    print(limits_markdown(report))
    print("여기서 멈춥니다. 결과를 사용자에게 보고하고 입력 정책을 확인받은 뒤 run_inkling_v10.py로 실행하세요.")


def limits_markdown(r):
    def row(name, policy, p):
        fits = "확인 못 함" if p["fits"] is None else ("예" if p["fits"] else "**아니오**")
        est = "" if p["tokenSource"] == "server" else " (추정)"
        return f"| {name} | {policy} | {p['chars']:,} | {p['promptTokens']:,}{est} | {fits} |"

    lines = [f"# v10 입력 크기 확인 ({r['checkedAtUtc']})", "",
             f"- 모델: `{r['model']}`, 최대 길이(max_model_len): "
             + (f"**{r['maxModelLen']:,}토큰** ({r['source']})" if r["maxModelLen"] else f"**확인 못 함** ({r['source']})"),
             f"- 출력 여유분: {r['outputReserve']:,}토큰 (입력 + 여유분이 최대 길이 이하여야 실행 가능)",
             f"- 공고 선택: {r['selection']['mode']} → {', '.join(r['selection']['bcIdx']) or '없음'}", "",
             "| 작업 | 정책 | 글자 수 | 입력 토큰 | 실행 가능 |", "| --- | --- | ---: | ---: | --- |"]
    lines += [row(bid, policy, p) for bid, e in r["notices"].items() for policy, p in e["policies"].items()]
    lines += [row("기술 조사", mode, p) for mode, p in r["research"].items()]
    lines += ["", "| 공고 | 문서 | 종류 | 글자 수 | 비고 |", "| --- | --- | --- | ---: | --- |"]
    for bid, e in r["notices"].items():
        lines.append(f"| {bid} | 공고 본문 | 본문 | {e['bodyChars']:,} | |")
        for d in e["documents"]:
            lines.append(f"| {bid} | {d['name']} | {d['kind']} | {d['chars'] or 0:,} | {d.get('unsupported') or ''} |")
    lines += ["", "| 기술 조사 문서 | 관점 | 글자 수 | 비고 |", "| --- | --- | ---: | --- |"]
    for d in r.get("researchDocs", []):
        lines.append(f"| {d['framework']} {d['url']} | {d['aspect']} | {d['chars']:,} | {d.get('error') or ''} |")
    return "\n".join(lines) + "\n"


# ---------------------------------------------------------------- 입찰

FIT = re.compile(r"적합도\s*\**\s*[:：]\s*\**\s*([1-5])")
REASON = re.compile(r"이유\s*\**\s*[:：]\s*\**\s*(.+)")
SUMMARY_LINE = re.compile(r"^\s*(?:[-*]\s*)?(?:\d[.)]\s*|[①②③]\s*)(.+)$")


def parse_fit(answer):
    """답의 "적합도 판단" 절에서 점수·이유·요약을 뽑는다. 형식이 다르면 parsed=false로 남기고 다시 묻지 않는다."""
    idx = answer.rfind("적합도 판단")
    section = answer[idx:] if idx >= 0 else ""
    score, reason = FIT.search(section), REASON.search(section)
    summary = []
    tail = section[section.find("요약"):] if "요약" in section else ""
    for line in tail.splitlines()[1:]:
        m = SUMMARY_LINE.match(line)
        if m:
            summary.append(m.group(1).strip())
        if len(summary) == 3:
            break
    if len(summary) < 3:  # 요약을 한 줄에 쓴 경우: ①②③·(1)(2)(3) 표시로, 없으면 문장 끝으로 나눈다
        line = re.sub(r"^.*?요약\s*\**\s*[:：]?\s*\**", "", tail.splitlines()[0] if tail else "").strip()
        parts = [p.strip() for p in re.split(r"[①②③]|\(\d\)", line) if p.strip()]
        if len(parts) != 3:
            parts = [p.strip() for p in re.split(r"(?<=[.다])\s+(?=\S)", line) if p.strip()]
        if len(parts) == 3:
            summary = parts
    return {"fitScore": int(score.group(1)) if score else None,
            "fitReason": reason.group(1).strip() if reason else None,
            "summary": summary, "parsed": bool(score and reason and len(summary) == 3)}


def bids_direct(out, check_dir, policy):
    limits = read_json(check_dir / "limits.json")
    out.mkdir(parents=True, exist_ok=True)
    results = []
    for bid, entry in limits["notices"].items():
        payload = read_json(check_dir / f"request-{bid}-{policy}.json")
        shutil.copyfile(check_dir / f"bid-{bid}-evidence.json", out / f"bid-{bid}-evidence.json")
        label(f"direct-bid-{bid}")
        print(f"bids-direct: {bid} ({policy})", flush=True)
        body, _ = http(out, f"direct-bid-{bid}", "POST", PROXY + "/v1/chat/completions", payload, timeout=3600)
        answer, finish = answer_of(body)
        (out / f"bid-{bid}-direct.report.md").write_text(answer.strip() + "\n", encoding="utf-8")
        results.append({"bcIdx": bid, "title": entry["title"], "url": entry["url"], "finishReason": finish,
                        **parse_fit(answer)})
    save_json(out / "direct-recommendations.json", results)


def bids_agent(out, analysis_dir, check_dir):
    out.mkdir(parents=True, exist_ok=True)
    label("agent-bid-pipeline")
    baseline, _ = http(out, "agent-bid-baseline", "GET", APP + "/api/bids/recommendations")
    if baseline.get("items"):
        raise RuntimeError("8081에 이전 추천 결과가 있습니다. 빈 출력 폴더로 앱을 띄우세요")
    print("bids-agent: start", flush=True)
    start = time.perf_counter()
    http(out, "agent-bid-start", "POST", APP + "/api/bids/recommendations/run")
    final, polls = None, []
    while time.perf_counter() - start < 7200:
        data = requests.get(APP + "/api/bids/recommendations", timeout=30).json()
        polls.append({"atUtc": now_utc(), "running": data.get("running"), "progress": data.get("progress"),
                      "lastError": data.get("lastError")})
        if not data.get("running") and data.get("lastRunAt") != baseline.get("lastRunAt"):
            final = data
            break
        if not data.get("running") and data.get("lastError"):
            raise RuntimeError(data["lastError"])
        time.sleep(1)
    save_json(out / "agent-bid-polls.json", polls)
    save_json(out / "agent-bid-wall.json", {"durationMs": round((time.perf_counter() - start) * 1000)})
    if final is None:
        raise TimeoutError("에이전트 추천이 끝나지 않았습니다")
    save_json(out / "agent-recommendations.json", final)
    for item in final["items"]:
        report = analysis_dir / f"{item['bcIdx']}.md"
        if report.is_file():
            shutil.copyfile(report, out / f"bid-{item['bcIdx']}-agent.report.md")
    expected = set(read_json(check_dir / "limits.json")["notices"])
    got = {item["bcIdx"] for item in final["items"]}
    save_json(out / "notice-match.json", {"check": sorted(expected), "agent": sorted(got), "same": expected == got})
    if expected != got:
        print(f"bids-agent: 후보가 check와 다릅니다 check={sorted(expected)} agent={sorted(got)}", flush=True)
    print("bids-agent: done", flush=True)


# ---------------------------------------------------------------- 기술 조사

def research_direct(out, check_dir):
    out.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(check_dir / "research-docs.json", out / "research-docs.json")
    for mode in RESEARCH_MODES:
        payload = read_json(check_dir / f"request-research-{mode}.json")
        label(f"direct-research-{mode}")
        print(f"research-direct: {mode}", flush=True)
        body, _ = http(out, f"direct-research-{mode}", "POST", PROXY + "/v1/chat/completions", payload, timeout=3600)
        answer, _ = answer_of(body)
        (out / f"research-direct-{mode}.report.md").write_text(answer.strip() + "\n", encoding="utf-8")


def research_agent(out, check_dir):
    out.mkdir(parents=True, exist_ok=True)
    question = (check_dir / "research-question.txt").read_text(encoding="utf-8")
    label("agent-research")
    print("research-agent: start", flush=True)
    body, _ = http(out, "agent-research", "POST", APP + "/api/research", {"query": question}, timeout=3600)
    (out / "research-agent.report.md").write_text((body.get("reportMarkdown") or "").strip() + "\n", encoding="utf-8")
    print(f"research-agent: {body.get('status')} sources={len(body.get('sources') or [])}", flush=True)


ASPECTS = {"도구 호출": r"도구\s*호출|tool\s*call|function\s*call|@Tool",
           "MCP": r"(?<![A-Za-z])MCP(?![A-Za-z])|Model Context Protocol",
           "Spring 통합": r"Spring\s*(Boot|통합)|스타터|starter|자동\s*구성|auto-?config",
           "운영": r"운영|관측|모니터링|observab|metric|tracing|Micrometer"}
URL = re.compile(r"https?://[^\s)>\]\"'`|]+")


def norm_url(url):
    url = url.rstrip(".,;:").split("#")[0].rstrip("/")
    return re.sub(r"/blob/(?:main|master|HEAD)/", "/blob/*/", url)


def research_check(run):
    """보고서마다 네 관점과 상황별 권장이 있는지, 인용 URL이 실제로 붙이거나 읽은 자료인지 본다."""
    results = {}
    provided = set()
    if (run / "research-docs.json").exists():
        provided = {norm_url(d["url"]) for d in read_json(run / "research-docs.json") if d.get("text")}
    read_by_agent = set()
    if (run / "agent-research.response.json").exists():
        response = read_json(run / "agent-research.response.json")
        read_by_agent = {norm_url(s["url"]) for s in response.get("sources") or []}
    for report in sorted(run.glob("research-*.report.md")):
        name = report.name[len("research-"):-len(".report.md")]
        text = report.read_text(encoding="utf-8")
        body = re.split(r"^#+\s*(?:실제\s*)?조회한 출처|^#+\s*조회 기록이 없는", text, flags=re.M)[0]
        cited = sorted({norm_url(u) for u in URL.findall(body)})
        allowed = read_by_agent if name == "agent" else provided if name == "direct-docs" else set()
        results[name] = {"chars": len(body),
                         "aspects": {a: bool(re.search(p, body, re.I)) for a, p in ASPECTS.items()},
                         "recommendation": bool(re.search(r"상황|권장|추천|적합", body)),
                         "cited": len(cited), "verified": len([u for u in cited if u in allowed]),
                         "unverified": [u for u in cited if u not in allowed]}
    save_json(run / "research-check.json", results)
    return results


# ---------------------------------------------------------------- 집계

def usage_of(response):
    u = response.get("usage") or {}
    return {"prompt": u.get("prompt_tokens") or 0, "completion": u.get("completion_tokens") or 0,
            "reasoning": (u.get("completion_tokens_details") or {}).get("reasoning_tokens") or 0}


def group_of(meta_label, request):
    if meta_label.startswith("direct-") or meta_label == "agent-research":
        return meta_label  # direct-bid-<공고>, direct-research-<mode>, agent-research
    if meta_label != "agent-bid-pipeline":
        return f"other-{meta_label}"
    step = "analysis" if request.get("tools") else "fit"
    ids = re.findall(r"bcIdx[=:\s\"]*(\d{4,10})", json.dumps(request, ensure_ascii=False))
    return f"agent-bid-{step}-{ids[0] if ids else 'unknown'}"


def summarize(run):
    calls, groups = [], defaultdict(lambda: {"calls": 0, "prompt": 0, "completion": 0, "reasoning": 0,
                                             "durationMs": 0, "maxPrompt": 0})
    model_dir = run / "model-calls"
    for meta_path in sorted(model_dir.glob("*.meta.json")):
        stem = meta_path.name[:-len(".meta.json")]
        meta = read_json(meta_path)
        request = read_json(model_dir / f"{stem}.request.json")
        try:
            response = read_json(model_dir / f"{stem}.response.json")
        except ValueError:
            response = {}
        request = request["body"] if isinstance(request.get("body"), dict) else request
        response = response["body"] if isinstance(response.get("body"), dict) else response
        u = usage_of(response)
        group = group_of(meta["label"], request)
        calls.append({"call": stem, "group": group, "status": meta.get("statusCode"),
                      "durationMs": meta.get("durationMs"), "messages": len(request.get("messages", [])), **u,
                      "finishReason": (response.get("choices") or [{}])[0].get("finish_reason")})
        g = groups[group]
        g["calls"] += 1
        g["durationMs"] += meta.get("durationMs") or 0
        g["maxPrompt"] = max(g["maxPrompt"], u["prompt"])
        for k in ("prompt", "completion", "reasoning"):
            g[k] += u[k]
    save_json(run / "token-breakdown.json", {"calls": calls, "groups": dict(groups)})
    return dict(groups)


def rows_of(run):
    """회차 하나의 (작업, 대상, 경로)별 합계."""
    if not (run / "token-breakdown.json").exists():
        return []
    groups = read_json(run / "token-breakdown.json")["groups"]
    fits = {}
    if (run / "direct-recommendations.json").exists():
        for r in read_json(run / "direct-recommendations.json"):
            fits[("direct", r["bcIdx"])] = r["fitScore"]
    if (run / "agent-recommendations.json").exists():
        for r in read_json(run / "agent-recommendations.json")["items"]:
            fits[("agent", r["bcIdx"])] = r.get("fitScore")
    specs = []
    bids = sorted({m.group(1) for g in groups for m in [re.search(r"bid-(?:analysis-|fit-)?(\d+)$", g)] if m})
    for bid in bids:
        specs.append(("입찰", bid, "direct", [f"direct-bid-{bid}"], fits.get(("direct", bid))))
        specs.append(("입찰", bid, "agent", [f"agent-bid-analysis-{bid}", f"agent-bid-fit-{bid}"], fits.get(("agent", bid))))
    for mode in RESEARCH_MODES:
        specs.append(("기술 조사", "-", f"direct-{mode}", [f"direct-research-{mode}"], None))
    specs.append(("기술 조사", "-", "agent", ["agent-research"], None))
    rows = []
    for task, item, path, names, fit in specs:
        parts = [groups[n] for n in names if n in groups]
        if not parts:
            continue
        row = {"run": run.name, "task": task, "item": item, "path": path,
               "calls": sum(p["calls"] for p in parts), "sec": sum(p["durationMs"] for p in parts) / 1000,
               **{k: sum(p[k] for p in parts) for k in ("prompt", "completion", "reasoning")}, "fitScore": fit}
        row["total"] = row["prompt"] + row["completion"]
        rows.append(row)
    return rows


def rows_table(rows):
    lines = ["| 작업 | 대상 | 경로 | 회차 | 모델 호출 | 시간 | 입력 | 출력(추론) | 총 토큰 | 적합도 |",
             "| --- | --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |"]
    for r in rows:
        lines.append(f"| {r['task']} | {r['item']} | {r['path']} | {r['run'][-2:]} | {r['calls']} | {r['sec']:.0f}초 "
                     f"| {r['prompt']:,} | {r['completion']:,} ({r['reasoning']:,}) | {r['total']:,} "
                     f"| {r['fitScore'] if r['fitScore'] is not None else '-'} |")
    return lines


def aggregate(runs, out):
    rows = [r for run in runs for r in rows_of(run)]
    lines = rows_table(sorted(rows, key=lambda r: (r["task"], r["item"], r["path"], r["run"])))
    lines += ["", "| 작업 | 대상 | 경로 | 회차 수 | 평균 시간 | 평균 총 토큰 | 평균 입력 | 평균 출력 |",
              "| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |"]
    keyed = defaultdict(list)
    for r in rows:
        keyed[(r["task"], r["item"], r["path"])].append(r)
    for (task, item, path), rs in sorted(keyed.items()):
        mean = lambda k: statistics.mean(x[k] for x in rs)
        sd = statistics.stdev(x["sec"] for x in rs) if len(rs) > 1 else 0
        lines.append(f"| {task} | {item} | {path} | {len(rs)} | {mean('sec'):.0f}초 (±{sd:.0f}) | {mean('total'):,.0f} "
                     f"| {mean('prompt'):,.0f} | {mean('completion'):,.0f} |")
    text = "\n".join(lines) + "\n"
    out.mkdir(parents=True, exist_ok=True)
    (out / "aggregate.md").write_text(text, encoding="utf-8")
    save_json(out / "aggregate.json", rows)
    print(text)


# ---------------------------------------------------------------- 진행 기록

STEP_NAMES = {"bids-direct": "입찰 직접", "research-direct": "기술 조사 직접",
              "bids-agent": "입찰 에이전트", "research-agent": "기술 조사 에이전트"}


def check_lines(script, base, run):
    """검사 스크립트 출력에서 이 회차 줄만 가져온다."""
    try:
        output = subprocess.run([sys.executable, str(ROOT / "scripts" / script), str(base)], capture_output=True,
                                text=True, encoding="utf-8", timeout=120).stdout
    except (subprocess.SubprocessError, OSError) as error:
        return [f"검사 실패: {error}"]
    return [line for line in output.splitlines() if line.startswith(run.name + " ")]


def progress(base):
    """status.json과 회차 폴더로 progress.md를 다시 만든다. 실행기가 단계마다 부른다."""
    status = read_json(base / "status.json") if (base / "status.json").exists() else {"runs": {}}
    now = datetime.now(KST).strftime("%Y-%m-%d %H:%M:%S")
    lines = ["# v10 진행 기록", "",
             f"자동 갱신 · 마지막 갱신 {now} (Asia/Seoul) · "
             f"계획: [v10 실행계획](../../docs/inkling_comparison_v10_plan.md)", "",
             "## 진행 상황", "", "| 회차 | 입력 정책 | 순서 | 상태 | 시작 | 끝 |", "| --- | --- | --- | --- | --- | --- |"]
    for name, r in status["runs"].items():
        order = " → ".join(STEP_NAMES.get(s, s) for s in r["order"])
        state = r["state"] if r["state"] != "running" else f"진행 중: {STEP_NAMES.get(r.get('current'), r.get('current'))}"
        lines.append(f"| {name} | {r.get('input', status.get('input'))} | {order} | {state} "
                     f"| {r.get('startedAt', '')} | {r.get('finishedAt', '')} |")
    for name, r in status["runs"].items():
        run = Path(r["dir"])
        lines += ["", f"## {name}", ""]
        steps = r.get("steps", {})
        if steps:
            lines += ["| 단계 | 결과 | 시작 | 끝 | 시작 전 대기 | 측정 중 서버 |", "| --- | --- | --- | --- | ---: | --- |"]
            for step, s in steps.items():
                load = s.get("load") or {}
                load_text = (f"최대 실행 {load.get('maxRunning')}, 최대 대기 {load.get('maxWaiting')}, "
                             f"{load.get('serverTokPerSec')} 토큰/초") if "maxRunning" in load else "-"
                wait = f"{s['idleWaitSec']}초" if "idleWaitSec" in s else "-"
                result = "진행 중" if "exit" not in s else ("완료" if s["exit"] == 0 else f"**실패 (exit {s['exit']})**")
                lines.append(f"| {STEP_NAMES.get(step, step)} | {result} | {s.get('startedAt', '')} "
                             f"| {s.get('finishedAt', '')} | {wait} | {load_text} |")
        rows = rows_of(run)
        if rows:
            lines += ["", *rows_table(rows)]
        facts = check_lines("check_bid_report_facts.py", base, run)
        numbers = check_lines("check_bid_report_numbers.py", base, run)
        if facts or numbers:
            lines += ["", "입찰 보고서 자동 검사:", ""] + [f"- {l[len(run.name) + 1:]}" for l in facts + numbers]
        if any(run.glob("research-*.report.md")):
            lines += ["", "기술 조사 보고서 자동 검사:", "",
                      "| 경로 | 길이 | 네 관점 | 상황별 권장 | 인용 URL | 확인된 인용 | 확인 안 된 인용 |",
                      "| --- | ---: | --- | --- | ---: | ---: | ---: |"]
            for path, c in research_check(run).items():
                missing = [a for a, ok in c["aspects"].items() if not ok]
                lines.append(f"| {path} | {c['chars']:,}자 | {'모두' if not missing else '빠짐: ' + ', '.join(missing)} "
                             f"| {'있음' if c['recommendation'] else '없음'} | {c['cited']} | {c['verified']} "
                             f"| {len(c['unverified'])} |")
        reports = sorted(p.name for p in run.glob("*.report.md"))
        if reports:
            rel = run.relative_to(base).as_posix()
            lines += ["", "보고서: " + " · ".join(f"[{n}]({rel}/{n})" for n in reports)]
    (base / "progress.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    c = sub.add_parser("check")
    c.add_argument("--out", type=Path, required=True)
    c.add_argument("--notices", help="공고 번호를 쉼표로. 없으면 게시판을 스캔해 마감 전 후보를 쓴다")
    c.add_argument("--output-reserve", type=int, default=DEFAULT_OUTPUT_RESERVE)
    d = sub.add_parser("bids-direct")
    d.add_argument("--out", type=Path, required=True)
    d.add_argument("--check", type=Path, required=True)
    d.add_argument("--input", choices=POLICIES, required=True)
    a = sub.add_parser("bids-agent")
    a.add_argument("--out", type=Path, required=True)
    a.add_argument("--analysis-dir", type=Path, required=True)
    a.add_argument("--check", type=Path, required=True)
    for name in ("research-direct", "research-agent"):
        r = sub.add_parser(name)
        r.add_argument("--out", type=Path, required=True)
        r.add_argument("--check", type=Path, required=True)
    for name in ("summarize", "research-check"):
        sub.add_parser(name).add_argument("run", type=Path)
    sub.add_parser("progress").add_argument("base", type=Path)
    g = sub.add_parser("aggregate")
    g.add_argument("runs", type=Path, nargs="+")
    g.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "check":
        notices = [n.strip() for n in args.notices.split(",")] if args.notices else None
        check(args.out.resolve(), notices, args.output_reserve)
    elif args.command == "bids-direct":
        bids_direct(args.out.resolve(), args.check.resolve(), args.input)
    elif args.command == "bids-agent":
        bids_agent(args.out.resolve(), args.analysis_dir.resolve(), args.check.resolve())
    elif args.command == "research-direct":
        research_direct(args.out.resolve(), args.check.resolve())
    elif args.command == "research-agent":
        research_agent(args.out.resolve(), args.check.resolve())
    elif args.command == "summarize":
        print(json.dumps(summarize(args.run.resolve()), ensure_ascii=False, indent=2))
    elif args.command == "research-check":
        print(json.dumps(research_check(args.run.resolve()), ensure_ascii=False, indent=2))
    elif args.command == "progress":
        progress(args.base.resolve())
    else:
        aggregate([r.resolve() for r in args.runs], args.out.resolve())


if __name__ == "__main__":
    main()
