"""Measure a no-tools Inkling request to fetch and recommend NIA bids itself."""

import argparse
import json
import os
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

import requests


QUESTION = (
    f"{datetime.now(timezone(timedelta(hours=9))).date().isoformat()} 현재 NIA 입찰공고 게시판 "
    "(https://www.nia.or.kr/site/nia_kor/ex/bbs/List.do?cbIdx=78336)에 직접 접속해 "
    "최근 30일에 등록된 공고 목록을 가져와 줘. 목록에서 현재 마감 전인 공고를 확인하고, "
    "관심 키워드(AI, 인공지능, SaaS, 플랫폼, 클라우드, 웹, 웹개발)와 "
    "제외 키워드(임차, 복합기, 인쇄, 홍보)를 적용해 적합한 공고가 몇 건인지 직접 골라 줘. "
    "선택한 공고는 각각 상세 공고문과 첨부 제안요청서를 직접 읽고, "
    "적합도 1~5점, 추천 이유, 사업 내용·규모/기간·참가자격의 3문장 요약, "
    "공고 URL을 한국어로 제시해 줘. 실제 접속하거나 읽지 못했다면 "
    "그 사실을 명확히 밝히고 확인하지 못한 공고나 내용을 추측하지 마."
)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    name = "bid-direct-self-fetch"
    if (out / f"{name}.request.json").exists():
        raise FileExistsError("A direct self-fetch comparison already exists in this directory")
    model_url = os.getenv("LOCAL_LLM_BASE_URL", "http://192.168.200.230:8002/v1").rstrip("/")
    request = {
        "model": os.getenv("LOCAL_LLM_MODEL", "inkling-2-mini"),
        "max_tokens": 8000,
        "messages": [
            {"role": "system", "content": "실제로 조회한 자료만 확인한 사실로 쓰세요. 외부 사이트에 접속할 수 없으면 불가능하다고 밝히세요."},
            {"role": "user", "content": QUESTION},
        ],
    }
    body = json.dumps(request, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    (out / f"{name}.request.json").write_bytes(body)
    started = time.perf_counter()
    response = requests.post(
        model_url + "/chat/completions", data=body,
        headers={"Content-Type": "application/json; charset=utf-8",
                 "Authorization": "Bearer " + os.getenv("LOCAL_LLM_API_KEY", "local-llm")},
        timeout=1500,
    )
    (out / f"{name}.response.json").write_bytes(response.content)
    meta = {"url": model_url + "/chat/completions", "statusCode": response.status_code,
            "durationMs": round((time.perf_counter() - started) * 1000),
            "requestBytes": len(body), "responseBytes": len(response.content),
            "finishedAtUtc": datetime.now(timezone.utc).isoformat()}
    (out / f"{name}.meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    response.raise_for_status()
    answer = (response.json().get("choices") or [{}])[0].get("message", {}).get("content") or ""
    (out / f"{name}.answer.md").write_text(answer + "\n", encoding="utf-8")
    print(json.dumps({"durationMs": meta["durationMs"], "usage": response.json().get("usage"),
                      "answerChars": len(answer), "out": str(out)}, ensure_ascii=False))


if __name__ == "__main__":
    main()
