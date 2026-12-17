"""보고서마다 핵심 사실이 들어 있는지(원문 값과 같은 표현이 있는지)와 제출 순서를 뒤집었는지 검사한다.

공고별 사실은 bid_facts.json에 있다. 회차 폴더의 bid-<공고>-<경로>.report.md를 모두 찾는다
(경로: agent, direct, direct-matched 등). 사실 목록이 없는 공고는 건너뛰고 알린다.

사용: python scripts/check_bid_report_facts.py <회차들의 상위 폴더> [사실 파일]
"""
import json
import re
import sys
from pathlib import Path

REPORT = re.compile(r"bid-(\d+)-(.+)\.report\.md")

root = Path(sys.argv[1])
facts_file = Path(sys.argv[2]) if len(sys.argv) > 2 else Path(__file__).with_name("bid_facts.json")
data = json.loads(facts_file.read_text(encoding="utf-8"))
reversed_order = data["_reversedOrder"]
skipped = set()

for run in sorted(p for p in root.glob("*") if p.is_dir()):
    for report in sorted(run.glob("bid-*-*.report.md")):
        bid, kind = REPORT.fullmatch(report.name).groups()
        facts = data.get(bid)
        if facts is None:
            skipped.add(bid)
            continue
        body = report.read_text(encoding="utf-8").split("## 실제 조회한 출처")[0]
        missing = [name for name, pattern in facts.items() if not re.search(pattern, body, re.S)]
        print(f"{run.name} {bid} {kind}: {len(body):,}자, JSON해석={'해석하지 못해' not in body}, "
              f"누락={missing or '없음'}, 순서반대={bool(re.search(reversed_order, body))}")

if skipped:
    print(f"사실 목록이 없어 건너뛴 공고: {', '.join(sorted(skipped))} ({facts_file.name}에 추가 필요)")
