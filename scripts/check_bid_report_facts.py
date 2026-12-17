"""v8 회차별 에이전트 보고서의 핵심 사실 포함 여부(원문 값과 일치하는 표현이 있는지) 검사."""
import re
import sys
from pathlib import Path

FACTS = {
    "30270": {
        "사업금액": r"228,684,820",
        "사업기간 종료": r"2027[./\s년]*0?4[./\s월]*30",
        "업종 1468": r"1468",
        "중소기업 한정": r"중소기업",
        "대기업·중견 제한": r"대기업|중견기업",
        "직접생산 8111189901": r"8111189901",
        "공동수급 5개사·10%": r"5개사.*10\s*%|10\s*%.*5개사",
        "기술90·가격10": r"90\s*%.*10\s*%",
        "협상적격 85%": r"85\s*%",
        "제출 순서(제안서→가격)": r"제안서\s*(?:온라인\s*)?제출\s*완료\s*후\s*가격입찰서",
    },
    "30266": {
        "사업금액": r"1,439,497,078",
        "사업기간 종료": r"2027[./\s년]*12[./\s월]*31",
        "업종 1468": r"1468",
        "중소기업 한정": r"중소기업",
        "대기업·중견 제한": r"대기업|중견기업",
        "직접생산 8111189901": r"8111189901",
        "공동수급 5개사·10%": r"5개사.*10\s*%|10\s*%.*5개사",
        "기술90·가격10": r"90\s*%.*10\s*%",
        "협상적격 85%": r"85\s*%",
        "제출 순서(제안서→가격)": r"제안서\s*(?:온라인\s*)?제출\s*완료\s*후\s*가격입찰서",
        "발표 15분·질의 10분": r"15\s*분.*10\s*분",
        "차등점수제": r"차등점수제",
    },
}
REVERSED = r"가격입찰서\s*(제출\s*)?(완료\s*)?후\s*제안서"

for run in sorted(p for p in Path(sys.argv[1]).glob("*-r*") if p.is_dir()):
    for bid, facts in FACTS.items():
        for kind in ("agent", "direct-matched"):
            report = run / f"bid-{bid}-{kind}.report.md"
            if not report.exists():
                continue
            text = report.read_text(encoding="utf-8")
            body = text.split("## 실제 조회한 출처")[0]
            missing = [name for name, pat in facts.items() if not re.search(pat, body, re.S)]
            reversed_order = bool(re.search(REVERSED, body))
            parsed = "해석하지 못해" not in body
            print(f"{run.name} {bid} {kind}: {len(body):,}자, JSON해석={parsed}, 누락={missing or '없음'}, "
                  f"순서반대={reversed_order}")
