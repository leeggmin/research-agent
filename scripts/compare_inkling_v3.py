"""Capture a direct Inkling call and the live 8080 agent research API response.

The bid comparison is implemented separately and uses the current scan results.
"""

import argparse
import json
import os
import time
from datetime import datetime, timezone
from pathlib import Path

import requests


MODEL = os.getenv("LOCAL_LLM_MODEL", "inkling-2-mini")
MODEL_URL = os.getenv("LOCAL_LLM_BASE_URL", "http://192.168.200.230:8002/v1").rstrip("/")
APP_URL = os.getenv("RESEARCH_AGENT_URL", "http://127.0.0.1:8080").rstrip("/")
QUESTION = (
    "2026-12-15 기준 Spring AI와 LangChain4j의 Java 에이전트 개발 기능을 비교해 줘. "
    "먼저 웹 검색으로 공식 자료를 찾고 원문을 확인해. 도구 호출, MCP, Spring 통합, 운영 관점에서 "
    "어떤 상황에 무엇이 적합한지 근거 URL과 함께 한국어로 정리해 줘."
)
BOUNDED_QUESTION = (
    "2026-12-15 기준 Spring AI와 LangChain4j의 Java 에이전트 도구 호출 방식만 비교해 줘. "
    "웹 검색은 프레임워크별 최대 1회, 원문 조회는 각 공식 문서 1건씩만 수행해. "
    "확인된 차이 2개와 선택 기준 1개를 근거 URL과 함께 한국어 800자 이내로 정리하고 "
    "확인 못 한 내용은 미확인으로 표시해."
)


SEEDED_QUESTION = (
    "2026-12-15 기준 Spring AI와 LangChain4j의 Java 도구 호출 방식을 비교해 줘. "
    "다음 공식 문서 원문 두 개를 반드시 readWebPage로 읽고, 확인된 차이 2개와 선택 기준 1개를 "
    "근거 URL과 함께 한국어 800자 이내로 정리해 줘. "
    "Spring AI: https://docs.spring.io/spring-ai/reference/api/tools.html ; "
    "LangChain4j: https://docs.langchain4j.dev/tutorials/tools/ . "
    "원문을 읽지 못한 항목은 미확인으로 표시해."
)


def capture(out, name, url, payload, timeout):
    raw = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    (out / f"{name}.request.json").write_bytes(raw)
    start = time.perf_counter()
    response = requests.post(
        url,
        data=raw,
        headers={"Content-Type": "application/json; charset=utf-8", **(
            {"Authorization": "Bearer " + os.getenv("LOCAL_LLM_API_KEY", "local-llm")}
            if url.startswith(MODEL_URL) else {})},
        timeout=timeout,
    )
    (out / f"{name}.response.json").write_bytes(response.content)
    (out / f"{name}.meta.json").write_text(json.dumps({
        "url": url, "durationMs": round((time.perf_counter() - start) * 1000),
        "statusCode": response.status_code, "requestBytes": len(raw),
        "responseBytes": len(response.content), "finishedAtUtc": datetime.now(timezone.utc).isoformat(),
    }, ensure_ascii=False, indent=2), encoding="utf-8")
    response.raise_for_status()
    return response.json()


def research(out, prefix="research", question=QUESTION):
    out.mkdir(parents=True, exist_ok=True)
    if (out / f"{prefix}-agent.response.json").exists():
        raise FileExistsError("This research comparison is already complete; use a new output directory")
    direct = {"model": MODEL, "max_tokens": 8000, "messages": [
        {"role": "system", "content": "한국어 기술 조사 보고서를 작성하세요. 조회하지 않은 출처는 실제 확인한 것처럼 인용하지 마세요."},
        {"role": "user", "content": question},
    ]}
    print("Direct Inkling research", flush=True)
    capture(out, f"{prefix}-direct", MODEL_URL + "/chat/completions", direct, timeout=1500)
    print("Live Tavily-enabled agent research", flush=True)
    capture(out, f"{prefix}-agent", APP_URL + "/api/research", {"query": question}, timeout=720)
    print(out, flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["research", "bounded", "seeded"])
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    if args.command == "research":
        research(args.out.resolve())
    elif args.command == "bounded":
        research(args.out.resolve(), "research-bounded", BOUNDED_QUESTION)
    else:
        research(args.out.resolve(), "research-seeded", SEEDED_QUESTION)


if __name__ == "__main__":
    main()
