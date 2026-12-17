"""보고서의 금액·코드·날짜·시각이 원문(공고 본문+첨부 추출본)에 있는지 검사한다. 원문에 없는 값만 출력한다."""
import json
import re
import sys
from pathlib import Path

TOKEN = re.compile(r"\d{1,3}(?:,\d{3})+|\d{4}[./]\s?\d{1,2}[./]\s?\d{1,2}|\d{1,2}:\d{2}|\d{5,}")


def norm(s):
    return re.sub(r"\s+", "", s)


def variants(tok):
    t = norm(tok)
    out = {t}
    m = re.fullmatch(r"(\d{4})[./](\d{1,2})[./](\d{1,2})", t)
    if m:
        y, mo, d = m.groups()
        for sep in ("/", "."):
            for a, b in ((mo, d), (mo.zfill(2), d.zfill(2)), (str(int(mo)), str(int(d)))):
                out.add(f"{y}{sep}{a}{sep}{b}")
    return out


def check(report, evidence):
    d = json.loads(evidence.read_text(encoding="utf-8"))
    source = norm(d["body"] + "".join(x.get("text", "") for x in d["documents"]))
    body = report.read_text(encoding="utf-8").split("## 실제 조회한 출처")[0]
    body = "\n".join(l for l in body.splitlines() if not l.startswith(">") and not l.startswith("<!--"))
    missing = sorted({tok for tok in TOKEN.findall(body) if not any(v in source for v in variants(tok))})
    total = len(set(TOKEN.findall(body)))
    return total, missing


# 사용: python check_bid_report_numbers.py <회차들의 상위 폴더> [원문 추출본 폴더]
# 원문 추출본(bid-<공고>-direct-evidence.json)은 회차 폴더에서 먼저 찾고, 없으면 두 번째 인자 폴더에서 찾는다.
fallback = Path(sys.argv[2]) if len(sys.argv) > 2 else None
for run in sorted(Path(sys.argv[1]).glob("*")):
    if not run.is_dir():
        continue
    for bid in ("30270", "30266"):
        evidence = run / f"bid-{bid}-direct-evidence.json"
        if not evidence.exists() and fallback is not None:
            evidence = fallback / f"bid-{bid}-direct-evidence.json"
        for kind in ("agent", "direct-matched"):
            report = run / f"bid-{bid}-{kind}.report.md"
            if report.exists() and evidence.exists():
                total, missing = check(report, evidence)
                print(f"{run.name} {bid} {kind}: 값 {total}개 중 원문에 없음 {len(missing)}개 {missing}")
