"""Compare one direct recommendation call against the fresh NIA agent pipeline.

The agent scans using its own current include/exclude profile. The direct call
receives that candidate set and raw NIA source excerpts in one request.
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

from compare_inkling import bid_evidence


APP = os.getenv("BID_AGENT_URL", "http://127.0.0.1:8081").rstrip("/")
PROXY = os.getenv("INKLING_CAPTURE_PROXY", "http://127.0.0.1:8999").rstrip("/")
MODEL = os.getenv("LOCAL_LLM_MODEL", "inkling-2-mini")


def save_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding="utf-8")


def logged_http(out, name, method, url, payload=None, timeout=30):
    raw = None if payload is None else json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    (out / f"{name}.request.json").write_bytes(raw or b"")
    start = time.perf_counter()
    response = requests.request(
        method, url, data=raw,
        headers={"Content-Type": "application/json; charset=utf-8", **(
            {"Authorization": "Bearer " + os.getenv("LOCAL_LLM_API_KEY", "local-llm")}
            if url.startswith(PROXY + "/v1/") else {})},
        timeout=timeout,
    )
    (out / f"{name}.response.json").write_bytes(response.content)
    save_json(out / f"{name}.meta.json", {"url": url, "method": method,
              "durationMs": round((time.perf_counter() - start) * 1000),
              "statusCode": response.status_code, "requestBytes": len(raw or b""),
              "responseBytes": len(response.content), "finishedAtUtc": datetime.now(timezone.utc).isoformat()})
    response.raise_for_status()
    return response.json()


def direct_payload(profile, items, evidence_by_id):
    per_notice = min(38000, max(8000, 100000 // max(1, len(items))))
    candidates = []
    truncation = []
    for item in items:
        evidence = evidence_by_id[item["bcIdx"]]
        body_cap = min(14000, per_notice // 2)
        rfp_cap = min(24000, per_notice - body_cap)
        docs = [d for d in evidence["documents"] if d["chars"] and "제안요청" in d["name"]]
        if not docs:
            docs = [d for d in evidence["documents"] if d["chars"]][:1]
        doc = docs[0] if docs else None
        candidates.append({
            "bcIdx": item["bcIdx"], "title": evidence["title"], "url": evidence["url"],
            "postedDate": item.get("postedDate"), "deadlineFromScan": item.get("deadline"),
            "budgetFromScan": item.get("budget"), "matchedKeywords": item.get("matchedKeywords"),
            "noticeBody": evidence["body"][:body_cap],
            "requestForProposal": None if doc is None else {"name": doc["name"], "url": doc["url"],
                "text": doc["text"][:rfp_cap]},
        })
        truncation.append({"bcIdx": item["bcIdx"], "noticeOriginalChars": len(evidence["body"]),
                           "noticeProvidedChars": min(len(evidence["body"]), body_cap),
                           "rfpOriginalChars": doc["chars"] if doc else 0,
                           "rfpProvidedChars": min(doc["chars"], rfp_cap) if doc else 0})
    system = (
        "당신은 NIA 입찰공고 추천 담당자입니다. 사용자 관심·제외 키워드와 제공한 모든 후보 공고의 원문을 보고 "
        "공고마다 적합도(1~5), 추천 이유, 사업 내용·규모/기간·참가자격의 정확히 3문장 요약을 만드세요. "
        "마감 여부와 제외 키워드도 반영하세요. 제공된 후보를 누락하지 말고, 확인되지 않은 사실은 추측하지 마세요. "
        "JSON 객체로만 답하세요: recommendations 배열(각 원소 bcIdx, fitScore, reason, summary 배열 3개, "
        "deadline, eligible, evidenceUrls, unknowns), rankedBcIdx 배열."
    )
    user = json.dumps({"profile": profile, "candidates": candidates}, ensure_ascii=False)
    return {"model": MODEL, "max_tokens": 12000,
            "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}]}, truncation


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--analysis-dir", required=True, type=Path)
    args = parser.parse_args()
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    if (out / "bid-agent-start.response.json").exists():
        raise FileExistsError("bid comparison already started; choose a new output directory")
    response = requests.post(PROXY + "/control/label", json={"label": "agent-bid-pipeline"}, timeout=10)
    response.raise_for_status()

    print("Fresh NIA agent scan and recommendation", flush=True)
    baseline_view = logged_http(out, "bid-agent-baseline", "GET", APP + "/api/bids/recommendations")
    baseline = baseline_view.get("lastRunAt")
    start = time.perf_counter()
    logged_http(out, "bid-agent-start", "POST", APP + "/api/bids/recommendations/run")
    first_snapshot = None
    polls = []
    final = None
    while time.perf_counter() - start < 7200:
        view = requests.get(APP + "/api/bids/recommendations", timeout=30)
        view.raise_for_status()
        data = view.json()
        polls.append({"atUtc": datetime.now(timezone.utc).isoformat(), "running": data.get("running"),
                      "scannedAt": data.get("scannedAt"), "progress": data.get("progress"),
                      "lastRunAt": data.get("lastRunAt"), "lastError": data.get("lastError")})
        if first_snapshot is None and data.get("scannedAt") and data.get("scannedAt") != baseline_view.get("scannedAt"):
            first_snapshot = data
            save_json(out / "bid-agent-candidates.json", first_snapshot)
            save_json(out / "bid-agent-scan-time.json", {"durationMs": round((time.perf_counter() - start) * 1000)})
            print(f"Agent selected {len(data['items'])} candidates", flush=True)
        if not data.get("running") and data.get("lastRunAt") != baseline:
            final = data
            break
        if not data.get("running") and data.get("lastError"):
            raise RuntimeError(data["lastError"])
        time.sleep(1)
    save_json(out / "bid-agent-polls.json", polls)
    save_json(out / "bid-agent-wall.json", {"durationMs": round((time.perf_counter() - start) * 1000)})
    if final is None or first_snapshot is None:
        raise TimeoutError("agent recommendation did not finish or candidate snapshot was not captured")
    logged_http(out, "bid-agent-final", "GET", APP + "/api/bids/recommendations")

    items = first_snapshot["items"]
    evidence_by_id = {}
    for item in items:
        bid_id = item["bcIdx"]
        evidence = bid_evidence(bid_id)
        evidence_by_id[bid_id] = evidence
        save_json(out / f"bid-{bid_id}-evidence.json", evidence)
        report = args.analysis_dir.resolve() / f"{bid_id}.md"
        if report.is_file():
            shutil.copyfile(report, out / f"bid-{bid_id}-agent.report.md")
            match = re.search(r"runId:\s*(research-[\w-]+)", report.read_text(encoding="utf-8"))
            if match:
                logged_http(out, f"bid-{bid_id}-agent-run", "GET", APP + "/api/research/" + match.group(1))
    if not items:
        print("No candidates; no direct model request needed", flush=True)
        return

    print(f"One direct Inkling call for all {len(items)} candidates", flush=True)
    payload, truncation = direct_payload(first_snapshot["profile"], items, evidence_by_id)
    save_json(out / "bid-direct-truncation.json", truncation)
    response = requests.post(PROXY + "/control/label", json={"label": "direct-bid-all"}, timeout=10)
    response.raise_for_status()
    logged_http(out, "bid-direct-all", "POST", PROXY + "/v1/chat/completions", payload, timeout=1500)
    print(out, flush=True)


if __name__ == "__main__":
    main()
