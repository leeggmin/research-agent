"""Summarize v4 artifacts: token/time per path, per-call breakdown, payload index."""

import argparse
import json
import re
from collections import defaultdict
from pathlib import Path


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def usage_of(response):
    u = response.get("usage") or {}
    return {"prompt": u.get("prompt_tokens") or 0, "completion": u.get("completion_tokens") or 0,
            "total": u.get("total_tokens") or 0,
            "reasoning": (u.get("completion_tokens_details") or {}).get("reasoning_tokens") or 0}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("run_dir", type=Path)
    run = parser.parse_args().run_dir.resolve()
    result = {}

    for name in ("research-direct", "bid-model-only"):
        if (run / f"{name}.response.json").is_file():
            response = read_json(run / f"{name}.response.json")
            result[name] = {**usage_of(response), "durationMs": read_json(run / f"{name}.meta.json")["durationMs"],
                            "finishReason": (response.get("choices") or [{}])[0].get("finish_reason"),
                            "answerChars": len((run / f"{name}.answer.md").read_text(encoding="utf-8"))}
    if (run / "research-agent.response.json").is_file():
        agent = read_json(run / "research-agent.response.json")
        trace = agent.get("toolTrace") or []
        result["research-agent"] = {"status": agent.get("status"), "stopReason": agent.get("stopReason"),
                                    "metrics": agent.get("metrics"), "sources": len(agent.get("sources") or []),
                                    "unverifiedCitations": agent.get("unverifiedCitations"),
                                    "toolCalls": [{k: t.get(k) for k in ("tool", "input", "outcome", "message")}
                                                  for t in trace],
                                    "httpMs": read_json(run / "research-agent.meta.json")["durationMs"]}

    calls, groups = [], defaultdict(lambda: {"calls": 0, "prompt": 0, "completion": 0, "reasoning": 0,
                                             "total": 0, "durationMs": 0, "maxPrompt": 0})
    model_dir = run / "model-calls"
    for meta_path in sorted(model_dir.glob("*.meta.json")):
        stem = meta_path.name.removesuffix(".meta.json")
        meta = read_json(meta_path)
        request = read_json(model_dir / f"{stem}.request.json")
        try:
            response = read_json(model_dir / f"{stem}.response.json")
        except json.JSONDecodeError:
            response = {}
        u = usage_of(response)
        matched = re.fullmatch(r"direct-matched-(\d+)-(analysis|fit)", meta["label"])
        if meta["label"] == "direct-bid-self-scan":
            category, bid = "direct", "all"
        elif matched:  # v9: 에이전트와 같은 입력으로 도구 없이 부른 직접 경로
            category, bid = "direct-" + matched.group(2), matched.group(1)
        else:
            category = "analysis" if request.get("tools") else "fit"
            ids = re.findall(r"bcIdx=(\d{1,10})", json.dumps(request, ensure_ascii=False))
            if category == "fit":
                # fit prompt has no bcIdx= text; take the id from the report header inside the prompt
                ids = re.findall(r"bcIdx[=:\s\"]*(\d{4,10})", json.dumps(request, ensure_ascii=False)) or ids
            bid = ids[0] if ids else "unknown"
        row = {"call": stem, "category": category, "bidId": bid, "status": meta["statusCode"],
               "durationMs": meta["durationMs"], "messages": len(request.get("messages", [])), **u,
               "finishReason": (response.get("choices") or [{}])[0].get("finish_reason")}
        calls.append(row)
        g = groups[f"{category}-{bid}"]
        g["calls"] += 1
        g["durationMs"] += meta["durationMs"]
        g["maxPrompt"] = max(g["maxPrompt"], u["prompt"])
        for k in ("prompt", "completion", "reasoning", "total"):
            g[k] += u[k]
    result["modelCalls"] = calls
    result["groups"] = dict(groups)
    for name in ("bid-direct-timing", "bid-agent-wall", "bid-agent-scan-time"):
        if (run / f"{name}.json").is_file():
            result[name] = read_json(run / f"{name}.json")
    (run / "token-breakdown.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")

    lines = ["# 실제 요청·응답 파일", "", "모델 서버와 애플리케이션 API에 보낸 JSON 본문과 받은 본문입니다. 인증 헤더는 저장하지 않았습니다.",
             "", "## 읽기 쉬운 결과", ""]
    for path in sorted(run.glob("*.answer.md")) + sorted(run.glob("*.report.md")):
        lines.append(f"- [{path.name}]({path.name})")
    lines += ["", "## API·직접 모델 호출", "", "| 단계 | 요청 | 응답 | 경과 시간 |", "| --- | --- | --- | ---: |"]
    for path in sorted(run.glob("*.request.json")):
        stem = path.name.removesuffix(".request.json")
        if (run / f"{stem}.meta.json").is_file():
            seconds = read_json(run / f"{stem}.meta.json")["durationMs"] / 1000
            lines.append(f"| {stem} | [요청]({path.name}) | [응답]({stem}.response.json) | {seconds:.1f}초 |")
    lines += ["", "## 캡처 프록시를 거친 모델 호출 (입찰)", "",
              "| 호출 | 공고 / 단계 | 요청 | 응답 | 입력 / 출력 / 총 토큰 | 시간 |", "| --- | --- | --- | --- | ---: | ---: |"]
    for r in calls:
        lines.append(f"| {r['call']} | {r['bidId']} / {r['category']} | [요청](model-calls/{r['call']}.request.json) | "
                     f"[응답](model-calls/{r['call']}.response.json) | {r['prompt']:,} / {r['completion']:,} / "
                     f"{r['total']:,} | {r['durationMs'] / 1000:.1f}초 |")
    (run / "payload-index.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(json.dumps({k: v for k, v in result.items() if k != "modelCalls"}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
