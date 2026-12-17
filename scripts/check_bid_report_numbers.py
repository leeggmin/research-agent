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


REPORT = re.compile(r"bid-(\d+)-(.+)\.report\.md")
EVIDENCE_NAMES = ("bid-{}-evidence.json", "bid-{}-direct-evidence.json")  # v10, v4~v9


def find_evidence(bid, folders):
    for folder in folders:
        for name in EVIDENCE_NAMES:
            path = folder / name.format(bid)
            if path.exists():
                return path
    return None


# 사용: python check_bid_report_numbers.py <회차들의 상위 폴더> [원문 추출본 폴더]
# 회차 폴더의 bid-<공고>-<경로>.report.md를 모두 검사한다. 원문 추출본은 회차 폴더, 두 번째 인자 폴더 순서로 찾는다.
fallback = [Path(sys.argv[2])] if len(sys.argv) > 2 else []
for run in sorted(Path(sys.argv[1]).glob("*")):
    if not run.is_dir():
        continue
    for report in sorted(run.glob("bid-*-*.report.md")):
        bid, kind = REPORT.fullmatch(report.name).groups()
        evidence = find_evidence(bid, [run, *fallback])
        if evidence is None:
            print(f"{run.name} {bid} {kind}: 원문 추출본 없음")
            continue
        total, missing = check(report, evidence)
        print(f"{run.name} {bid} {kind}: 값 {total}개 중 원문에 없음 {len(missing)}개 {missing}")
