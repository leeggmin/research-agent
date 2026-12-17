"""v8 반복 측정 집계: 회차별 경로 시간·토큰과 평균."""
import json
import statistics
import sys
from pathlib import Path

runs = [Path(p) for p in Path(sys.argv[1]).read_text(encoding="utf-8").split()] if len(sys.argv) > 1 else []
rows = []
for run in runs:
    t = json.loads((run / "token-breakdown.json").read_text(encoding="utf-8"))
    g = t["groups"]
    row = {"run": run.name,
           "directSec": t["bid-direct-timing"]["totalMs"] / 1000, "directTokens": g["direct-all"]["total"],
           "directModelSec": g["direct-all"]["durationMs"] / 1000,
           "agentSec": t["bid-agent-wall"]["durationMs"] / 1000,
           "agentTokens": sum(v["total"] for k, v in g.items() if k != "direct-all")}
    for k, v in g.items():
        if k != "direct-all":
            row[k] = {"calls": v["calls"], "sec": round(v["durationMs"] / 1000, 1), "total": v["total"],
                      "prompt": v["prompt"], "completion": v["completion"], "reasoning": v["reasoning"],
                      "maxPrompt": v["maxPrompt"]}
    rows.append(row)
print(json.dumps(rows, ensure_ascii=False, indent=1))
for key in ("directSec", "directTokens", "agentSec", "agentTokens"):
    vals = [r[key] for r in rows]
    print(key, [round(v, 1) for v in vals], "mean", round(statistics.mean(vals), 1),
          "sd", round(statistics.stdev(vals), 1) if len(vals) > 1 else "-")
