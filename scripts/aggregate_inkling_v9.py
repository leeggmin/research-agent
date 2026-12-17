"""v9 집계: 회차·공고·경로별 모델 호출 수, 시간, 입력·출력·추론 토큰, 생성 속도와 3회 평균.

사용: python scripts/aggregate_inkling_v9.py reports/inkling-comparison-v9/latest-runs.txt
"""
import json
import statistics
import sys
from pathlib import Path

PATHS = {"direct": ("direct-analysis", "direct-fit"), "agent": ("analysis", "fit")}
BIDS = ("30270", "30266")


def main():
    runs = [Path(p) for p in Path(sys.argv[1]).read_text(encoding="utf-8").split()]
    table = {}
    for run in runs:
        t = json.loads((run / "token-breakdown.json").read_text(encoding="utf-8"))
        groups = t["groups"]
        order = json.loads((run / "run-order.json").read_text(encoding="utf-8"))["order"]
        for path, (analysis, fit) in PATHS.items():
            for bid in BIDS:
                a, f = groups.get(f"{analysis}-{bid}"), groups.get(f"{fit}-{bid}")
                if not a or not f:
                    continue
                row = {"run": run.name, "order": "→".join(order), "analysisCalls": a["calls"],
                       "analysisSec": a["durationMs"] / 1000, "fitSec": f["durationMs"] / 1000,
                       "sec": (a["durationMs"] + f["durationMs"]) / 1000,
                       "prompt": a["prompt"] + f["prompt"], "completion": a["completion"] + f["completion"],
                       "reasoning": a["reasoning"] + f["reasoning"], "total": a["total"] + f["total"]}
                row["tokPerSec"] = row["completion"] / row["sec"]
                table.setdefault((path, bid), []).append(row)
    print("| 경로 | 공고 | 회차(순서) | 분석 호출 | 시간(분석+적합도) | 입력 | 출력(추론) | 총 토큰 | 생성 속도 |")
    print("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |")
    for (path, bid), rows in sorted(table.items(), key=lambda x: (x[0][1], x[0][0])):
        for r in rows:
            print(f"| {path} | {bid} | {r['run'][-2:]} ({r['order']}) | {r['analysisCalls']} | {r['sec']:.0f}초 "
                  f"({r['analysisSec']:.0f}+{r['fitSec']:.0f}) | {r['prompt']:,} | {r['completion']:,} ({r['reasoning']:,}) "
                  f"| {r['total']:,} | {r['tokPerSec']:.1f}/초 |")
    print()
    print("| 경로 | 공고 | 평균 시간 | 평균 총 토큰 | 평균 입력 | 평균 출력 | 평균 생성 속도 |")
    print("| --- | --- | ---: | ---: | ---: | ---: | ---: |")
    totals = {}
    for (path, bid), rows in sorted(table.items(), key=lambda x: (x[0][1], x[0][0])):
        mean = lambda k: statistics.mean(r[k] for r in rows)
        sd = lambda k: statistics.stdev(r[k] for r in rows) if len(rows) > 1 else 0
        print(f"| {path} | {bid} | {mean('sec'):.0f}초 (±{sd('sec'):.0f}) | {mean('total'):,.0f} | {mean('prompt'):,.0f} "
              f"| {mean('completion'):,.0f} | {mean('tokPerSec'):.1f}/초 |")
        for k in ("sec", "total", "prompt", "completion"):
            totals.setdefault(path, {}).setdefault(k, 0)
            totals[path][k] += mean(k)
    print()
    for path, v in totals.items():
        print(f"{path} 두 공고 합계(평균): {v['sec']:.0f}초, 총 {v['total']:,.0f} 토큰 (입력 {v['prompt']:,.0f}, 출력 {v['completion']:,.0f})")


if __name__ == "__main__":
    main()
