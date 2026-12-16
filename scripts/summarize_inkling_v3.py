"""Summarize the Tavily/live-8080 and dynamic NIA comparison artifacts."""

import argparse
import json
import re
from collections import defaultdict
from pathlib import Path


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def notice_id(request):
    first_user = next((m.get("content", "") for m in request.get("messages", []) if m.get("role") == "user"), "")
    match = re.search(r"bcIdx=(\d{1,10})", str(first_user))
    return match.group(1) if match else None


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("run_dir", type=Path)
    args = parser.parse_args()
    run = args.run_dir.resolve()
    calls = []
    groups = defaultdict(lambda: {"calls": 0, "promptTokens": 0, "completionTokens": 0,
                                  "reasoningTokens": 0, "totalTokens": 0, "modelDurationMs": 0})
    model_dir = run / "model-calls"
    for meta_path in sorted(model_dir.glob("*.meta.json")):
        stem = meta_path.name.removesuffix(".meta.json")
        meta = read_json(meta_path)
        request = read_json(model_dir / f"{stem}.request.json")
        response = read_json(model_dir / f"{stem}.response.json")
        usage = response.get("usage") or {}
        label = meta["label"]
        category = "direct-bid-all" if label == "direct-bid-all" else (
            "agent-fit" if not request.get("tools") else "agent-analysis")
        bid_id = notice_id(request) if label == "agent-bid-pipeline" else None
        if bid_id is None and label == "agent-bid-pipeline":
            text = json.dumps(request, ensure_ascii=False)
            ids = re.findall(r"bcIdx=(\d{1,10})", text)
            bid_id = ids[0] if ids else "unknown"
        tool_messages = [m for m in request.get("messages", []) if m.get("role") == "tool"]
        row = {"call": stem, "category": category, "bidId": bid_id,
               "durationMs": meta["durationMs"], "requestBytes": meta["requestBytes"],
               "messageCount": len(request.get("messages", [])), "toolMessageCount": len(tool_messages),
               "toolResultChars": sum(len(str(m.get("content") or "")) for m in tool_messages),
               "promptTokens": usage.get("prompt_tokens"),
               "completionTokens": usage.get("completion_tokens"),
               "reasoningTokens": (usage.get("completion_tokens_details") or {}).get("reasoning_tokens"),
               "totalTokens": usage.get("total_tokens"),
               "finishReason": (response.get("choices") or [{}])[0].get("finish_reason")}
        calls.append(row)
        group_name = f"{category}-{bid_id}" if bid_id else category
        group = groups[group_name]
        group["calls"] += 1
        group["modelDurationMs"] += row["durationMs"]
        for field in ("promptTokens", "completionTokens", "reasoningTokens", "totalTokens"):
            group[field] += row[field] or 0

    result = {"calls": calls, "totalsByGroup": dict(groups)}
    (run / "token-breakdown.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    answer_files = []
    for name, source, kind in (
        ("research-direct.answer.md", "research-direct.response.json", "model"),
        ("research-agent.report.md", "research-agent.response.json", "agent"),
        ("research-bounded-direct.answer.md", "research-bounded-direct.response.json", "model"),
        ("research-bounded-agent.report.md", "research-bounded-agent.response.json", "agent"),
        ("research-seeded-direct.answer.md", "research-seeded-direct.response.json", "model"),
        ("research-seeded-agent.report.md", "research-seeded-agent.response.json", "agent"),
        ("bid-direct-all.answer.md", "bid-direct-all.response.json", "model"),
    ):
        path = run / source
        if not path.is_file():
            continue
        response = read_json(path)
        content = ((response.get("choices") or [{}])[0].get("message", {}).get("content") or "") if kind == "model" else (response.get("reportMarkdown") or "")
        (run / name).write_text(content + "\n", encoding="utf-8")
        answer_files.append(name)

    lines = ["# 실제 요청·응답 파일", "", "모델 서버와 애플리케이션 API에 보낸 JSON 본문 및 받은 본문을 저장했습니다. 인증 헤더는 저장하지 않았습니다.",
             "", "## 읽기 쉬운 결과", ""]
    for name in answer_files:
        lines.append(f"- [{name}]({name})")
    for path in sorted(run.glob("bid-*-agent.report.md")):
        lines.append(f"- [{path.name}]({path.name})")
    if (run / "bid-agent-final.response.json").exists():
        lines.append("- [입찰 최종 추천](bid-agent-final.response.json)")
    lines.extend(["", "## API·직접 모델 호출", "", "| 단계 | 요청 본문 | 응답 본문 | 경과 시간 |", "| --- | --- | --- | ---: |"])
    for path in sorted(run.glob("*.request.json")):
        stem = path.name.removesuffix(".request.json")
        response = run / f"{stem}.response.json"
        meta = run / f"{stem}.meta.json"
        if not (response.exists() and meta.exists()):
            continue
        duration = read_json(meta)["durationMs"] / 1000
        lines.append(f"| {stem} | [요청]({path.name}) | [응답]({response.name}) | {duration:.1f}초 |")
    lines.extend(["", "## 입찰 에이전트 내부 모델 호출", "", "| 호출 | 공고/단계 | 요청 본문 | 응답 본문 | 입력 / 출력 / 총 토큰 |", "| --- | --- | --- | --- | ---: |"])
    for row in calls:
        stem = row["call"]
        lines.append(f"| {stem} | {row['bidId'] or '전체'} / {row['category']} | "
                     f"[요청](model-calls/{stem}.request.json) | [응답](model-calls/{stem}.response.json) | "
                     f"{row['promptTokens']} / {row['completionTokens']} / {row['totalTokens']} |")
    (run / "payload-index.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(json.dumps(result["totalsByGroup"], ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
