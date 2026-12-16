"""v4: plain Inkling call vs agent, for tech research and NIA bid recommendation.

Difference from v3: the direct bid path scans NIA itself (nia_scan.py) instead of
reusing the agent's candidate snapshot, and its prompt carries the same fitScore
rubric as LlmFitAssessor.

  research     direct Inkling (no tools) vs live 8080 agent (Tavily)
  bids-direct  own NIA scan + HWPX extraction + ONE Inkling call for all candidates
  bids-agent   fresh 8081 agent: scan -> per-notice analysis -> fit assessment
  bids-agent-resume  same, keeping the snapshot (re-processes only FAILED/PENDING notices)
  model-only   ask Inkling (no tools, no data) to visit NIA and recommend by itself
"""

import argparse
import json
import os
import re
import shutil
import time
from datetime import datetime, timezone
from pathlib import Path

import requests

import nia_scan

MODEL = os.getenv("LOCAL_LLM_MODEL", "inkling-2-mini")
MODEL_URL = os.getenv("LOCAL_LLM_BASE_URL", "http://192.168.200.230:8002/v1").rstrip("/")
RESEARCH_APP = os.getenv("RESEARCH_AGENT_URL", "http://127.0.0.1:8080").rstrip("/")
BID_APP = os.getenv("BID_AGENT_URL", "http://127.0.0.1:8081").rstrip("/")
PROXY = os.getenv("INKLING_CAPTURE_PROXY", "http://127.0.0.1:8999").rstrip("/")
TODAY = datetime.now(nia_scan.KST).date().isoformat()
PROFILE = {"include": ["AI", "인공지능", "SaaS", "플랫폼", "클라우드", "웹", "웹개발"],
           "exclude": ["임차", "복합기", "인쇄", "홍보"]}

RESEARCH_QUESTION = (
    f"{TODAY} 기준 Spring AI와 LangChain4j의 Java 에이전트 개발 기능을 비교해 줘. "
    "먼저 웹 검색으로 공식 자료를 찾고 원문을 확인해. 도구 호출, MCP, Spring 통합, 운영 관점에서 "
    "어떤 상황에 무엇이 적합한지 근거 URL과 함께 한국어로 정리해 줘."
)
RESEARCH_SYSTEM = "한국어 기술 조사 보고서를 작성하세요. 조회하지 않은 출처는 실제 확인한 것처럼 인용하지 마세요."

# Same rubric text as LlmFitAssessor.SYSTEM so the score scale is identical on both paths.
FIT_RUBRIC = (
    "fitScore 기준 (1~5 정수):\n"
    "- 5: 관심 분야가 사업의 핵심 과업이다 (예: AI 플랫폼 구축·운영이 사업의 중심).\n"
    "- 4: 핵심 과업의 상당 부분이 관심 분야와 관련 있다.\n"
    "- 3: 일부 과업이 관심 분야와 관련 있다.\n"
    "- 2: 관련성이 약하다 (부수적인 시스템 운영 등).\n"
    "- 1: 키워드가 사업명이나 개요에 우연히 포함됐을 뿐 관심 분야와 무관하다.\n"
)
BID_SYSTEM = (
    "당신은 NIA 입찰공고 추천 담당자입니다. 사용자 관심·제외 키워드와 제공한 모든 후보 공고의 공고문·제안요청서 발췌를 보고 "
    "공고마다 적합도(fitScore), 추천 이유(reason, 1~2문장), 정확히 3문장 요약(summary: 1) 사업 내용 2) 사업 규모와 기간 "
    "3) 참여 요건 핵심)을 만드세요. 마감 여부와 제외 키워드도 반영하세요. 제공된 후보를 누락하지 말고, "
    "제공된 자료에 없는 사실은 추측하지 마세요.\n\n" + FIT_RUBRIC + "\n"
    "JSON 객체로만 답하세요: recommendations 배열(각 원소 bcIdx, fitScore, reason, summary 배열 3개, "
    "deadline, eligible, evidenceUrls, unknowns), rankedBcIdx 배열."
)
BODY_CAP, RFP_CAP = 14_000, 24_000  # same per-notice excerpt caps as v3 (for <=2 candidates)

MODEL_ONLY_QUESTION = (
    f"{TODAY} 현재 NIA 입찰공고 게시판 (https://www.nia.or.kr/site/nia_kor/ex/bbs/List.do?cbIdx=78336)에 직접 접속해 "
    "최근 30일에 등록된 공고 목록을 가져와 줘. 목록에서 현재 마감 전인 공고를 확인하고, "
    "관심 키워드(AI, 인공지능, SaaS, 플랫폼, 클라우드, 웹, 웹개발)와 제외 키워드(임차, 복합기, 인쇄, 홍보)를 적용해 "
    "적합한 공고가 몇 건인지 직접 골라 줘. 선택한 공고는 각각 상세 공고문과 첨부 제안요청서를 직접 읽고, "
    "적합도 1~5점, 추천 이유, 사업 내용·규모/기간·참가자격의 3문장 요약, 공고 URL을 한국어로 제시해 줘. "
    "실제 접속하거나 읽지 못했다면 그 사실을 명확히 밝히고 확인하지 못한 공고나 내용을 추측하지 마."
)


def save_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding="utf-8")


def now_utc():
    return datetime.now(timezone.utc).isoformat()


def http(out, name, method, url, payload=None, timeout=30):
    raw = None if payload is None else json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    (out / f"{name}.request.json").write_bytes(raw or b"")
    is_model = "/v1/chat/completions" in url
    headers = {"Content-Type": "application/json; charset=utf-8"}
    if is_model:
        headers["Authorization"] = "Bearer " + os.getenv("LOCAL_LLM_API_KEY", "local-llm")
    started_at = now_utc()
    start = time.perf_counter()
    response = requests.request(method, url, data=raw, headers=headers, timeout=timeout)
    meta = {"url": url, "method": method, "startedAtUtc": started_at, "finishedAtUtc": now_utc(),
            "durationMs": round((time.perf_counter() - start) * 1000), "statusCode": response.status_code,
            "requestBytes": len(raw or b""), "responseBytes": len(response.content)}
    (out / f"{name}.response.json").write_bytes(response.content)
    save_json(out / f"{name}.meta.json", meta)
    response.raise_for_status()
    body = response.json()
    if is_model:
        answer = ((body.get("choices") or [{}])[0].get("message") or {}).get("content") or ""
        (out / f"{name}.answer.md").write_text(answer + "\n", encoding="utf-8")
    return body, meta


def label(name):
    requests.post(PROXY + "/control/label", json={"label": name}, timeout=10).raise_for_status()


def guard(out, name):
    out.mkdir(parents=True, exist_ok=True)
    if (out / f"{name}.response.json").exists():
        raise FileExistsError(f"{name} already measured in {out}; use a new directory")


def research(out):
    guard(out, "research-agent")
    direct = {"model": MODEL, "max_tokens": 8000, "messages": [
        {"role": "system", "content": RESEARCH_SYSTEM}, {"role": "user", "content": RESEARCH_QUESTION}]}
    print("research: direct Inkling", flush=True)
    http(out, "research-direct", "POST", MODEL_URL + "/chat/completions", direct, timeout=1500)
    print("research: 8080 agent", flush=True)
    body, _ = http(out, "research-agent", "POST", RESEARCH_APP + "/api/research", {"query": RESEARCH_QUESTION},
                   timeout=900)
    (out / "research-agent.report.md").write_text((body.get("reportMarkdown") or "") + "\n", encoding="utf-8")


def bids_direct(out):
    guard(out, "bid-direct")
    timings = {}
    print("bids-direct: own NIA scan", flush=True)
    start = time.perf_counter()
    candidates, scan_log = nia_scan.scan(PROFILE)
    timings["scanMs"] = round((time.perf_counter() - start) * 1000)
    save_json(out / "bid-direct-scan.json", {"profile": PROFILE, "log": scan_log, "candidates": [
        {k: v for k, v in c.items() if k != "detail"} for c in candidates]})
    print(f"bids-direct: {len(candidates)} candidates", flush=True)

    start = time.perf_counter()
    payload_candidates, truncation = [], []
    for c in candidates:
        d = c["detail"]
        docs = nia_scan.documents(d)
        save_json(out / f"bid-{c['bcIdx']}-direct-evidence.json", {**d, "documents": docs})
        rfp = next((x for x in docs if x["chars"] and "제안요청" in x["name"]), None) or \
            next((x for x in docs if x["chars"]), None)
        payload_candidates.append({
            "bcIdx": c["bcIdx"], "title": d["title"], "url": d["url"], "postedDate": c["postedDate"],
            "deadlineFromScan": c["deadline"], "budgetFromScan": c["budget"],
            "matchedKeywords": c["matchedKeywords"], "noticeBody": d["body"][:BODY_CAP],
            "requestForProposal": None if rfp is None else {"name": rfp["name"], "url": rfp["url"],
                                                            "text": rfp["text"][:RFP_CAP]}})
        truncation.append({"bcIdx": c["bcIdx"], "noticeOriginalChars": len(d["body"]),
                           "noticeProvidedChars": min(len(d["body"]), BODY_CAP),
                           "rfpName": rfp["name"] if rfp else None,
                           "rfpOriginalChars": rfp["chars"] if rfp else 0,
                           "rfpProvidedChars": min(rfp["chars"], RFP_CAP) if rfp else 0,
                           "documents": [{k: x.get(k) for k in ("name", "chars", "unsupported")} for x in docs]})
    timings["documentPrepMs"] = round((time.perf_counter() - start) * 1000)
    save_json(out / "bid-direct-truncation.json", truncation)
    if not candidates:
        save_json(out / "bid-direct-timing.json", timings)
        print("bids-direct: no candidates, no model call", flush=True)
        return
    user = json.dumps({"profile": PROFILE, "candidates": payload_candidates}, ensure_ascii=False)
    payload = {"model": MODEL, "max_tokens": 12000,
               "messages": [{"role": "system", "content": BID_SYSTEM}, {"role": "user", "content": user}]}
    label("direct-bid-self-scan")
    print("bids-direct: one Inkling call", flush=True)
    _, meta = http(out, "bid-direct", "POST", PROXY + "/v1/chat/completions", payload, timeout=1800)
    timings["modelMs"] = meta["durationMs"]
    timings["totalMs"] = timings["scanMs"] + timings["documentPrepMs"] + timings["modelMs"]
    save_json(out / "bid-direct-timing.json", timings)
    print(json.dumps(timings), flush=True)


def bids_agent(out, analysis_dir, resume=False):
    """resume=True keeps the existing snapshot so only FAILED/PENDING notices are processed again."""
    guard(out, "bid-agent-final")
    label("agent-bid-pipeline")
    baseline, _ = http(out, "bid-agent-baseline", "GET", BID_APP + "/api/bids/recommendations")
    if baseline.get("items") and not resume:
        raise RuntimeError("8081 already has recommendations; start it with an empty output dir")
    print("bids-agent: start", flush=True)
    start = time.perf_counter()
    http(out, "bid-agent-start", "POST", BID_APP + "/api/bids/recommendations/run")
    snapshot, final, polls = None, None, []
    while time.perf_counter() - start < 7200:
        data = requests.get(BID_APP + "/api/bids/recommendations", timeout=30).json()
        polls.append({"atUtc": now_utc(), "running": data.get("running"), "scannedAt": data.get("scannedAt"),
                      "progress": data.get("progress"), "lastRunAt": data.get("lastRunAt"),
                      "lastError": data.get("lastError")})
        if snapshot is None and data.get("scannedAt") and data.get("scannedAt") != baseline.get("scannedAt"):
            snapshot = data
            save_json(out / "bid-agent-candidates.json", data)
            save_json(out / "bid-agent-scan-time.json", {"durationMs": round((time.perf_counter() - start) * 1000)})
            print(f"bids-agent: {len(data['items'])} candidates", flush=True)
        if not data.get("running") and data.get("lastRunAt") != baseline.get("lastRunAt"):
            final = data
            break
        if not data.get("running") and data.get("lastError"):
            raise RuntimeError(data["lastError"])
        time.sleep(1)
    save_json(out / "bid-agent-polls.json", polls)
    save_json(out / "bid-agent-wall.json", {"durationMs": round((time.perf_counter() - start) * 1000)})
    if final is None:
        raise TimeoutError("agent recommendation did not finish")
    http(out, "bid-agent-final", "GET", BID_APP + "/api/bids/recommendations")
    for item in final["items"]:
        report = analysis_dir / f"{item['bcIdx']}.md"
        if report.is_file():
            shutil.copyfile(report, out / f"bid-{item['bcIdx']}-agent.report.md")
            run_id = re.search(r"runId:\s*(research-[\w-]+)", report.read_text(encoding="utf-8"))
            if run_id:
                try:
                    http(out, f"bid-{item['bcIdx']}-agent-run", "GET", BID_APP + "/api/research/" + run_id.group(1))
                except requests.HTTPError as error:
                    # runs live in memory: a report from before an app restart has no run record any more
                    if error.response is None or error.response.status_code != 404:
                        raise
    print("bids-agent: done", flush=True)


def model_only(out):
    guard(out, "bid-model-only")
    payload = {"model": MODEL, "max_tokens": 8000, "messages": [
        {"role": "system", "content": "실제로 조회한 자료만 확인한 사실로 쓰세요. 외부 사이트에 접속할 수 없으면 불가능하다고 밝히세요."},
        {"role": "user", "content": MODEL_ONLY_QUESTION}]}
    print("model-only: Inkling without data", flush=True)
    http(out, "bid-model-only", "POST", MODEL_URL + "/chat/completions", payload, timeout=1500)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("commands", nargs="+", choices=["research", "bids-direct", "bids-agent", "bids-agent-resume", "model-only"])
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--analysis-dir", type=Path, default=Path("reports/compare-bids-v4"))
    args = parser.parse_args()
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    save_json(out / "experiment.json", {"date": TODAY, "model": MODEL, "modelUrl": MODEL_URL,
                                        "researchApp": RESEARCH_APP, "bidApp": BID_APP, "profile": PROFILE,
                                        "commands": args.commands, "startedAtUtc": now_utc()})
    for command in args.commands:
        if command == "research":
            research(out)
        elif command == "bids-direct":
            bids_direct(out)
        elif command in ("bids-agent", "bids-agent-resume"):
            bids_agent(out, args.analysis_dir.resolve(), resume=command == "bids-agent-resume")
        else:
            model_only(out)
    print(out, flush=True)


if __name__ == "__main__":
    main()
