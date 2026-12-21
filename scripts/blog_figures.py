"""블로그 그림(SVG) 생성. 의존성 없음. 사용: python scripts/blog_figures.py docs/blog-images (PNG는 브라우저로 SVG를 렌더링해 만든다)"""
import sys
from pathlib import Path

OUT = Path(sys.argv[1])
OUT.mkdir(parents=True, exist_ok=True)

FONT = "Pretendard, 'Noto Sans KR', 'Malgun Gothic', 'Apple SD Gothic Neo', sans-serif"
INK, INK2, GRID, SURF = "#191919", "#666666", "#e6e6e6", "#ffffff"
BLUE, ORANGE = "#257de0", "#f47230"
BLUE_TINT, ORANGE_TINT, GRAY_TINT, GRAY_LINE = "#e6f0fc", "#fdebe1", "#f5f5f5", "#c8c8c8"


def svg(w, h, body):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}" '
            f'font-family="{FONT}">\n<rect width="{w}" height="{h}" fill="{SURF}"/>\n' + "\n".join(body) + "\n</svg>\n")


def text(x, y, s, size=13, color=INK, anchor="start", weight="normal"):
    return (f'<text x="{x}" y="{y}" font-size="{size}" fill="{color}" text-anchor="{anchor}" '
            f'font-weight="{weight}">{s}</text>')


def bar(x, y, w, h, color, r=4):
    """위쪽 끝만 둥근 막대(아래는 기준선에 붙음)."""
    r = min(r, h)
    return (f'<path d="M{x:.1f},{y + h:.1f} V{y + r:.1f} Q{x:.1f},{y:.1f} {x + r:.1f},{y:.1f} '
            f'H{x + w - r:.1f} Q{x + w:.1f},{y:.1f} {x + w:.1f},{y + r:.1f} V{y + h:.1f} Z" fill="{color}"/>')


def rect(x, y, w, h, color):
    return f'<rect x="{x:.1f}" y="{y:.1f}" width="{w:.1f}" height="{h:.1f}" fill="{color}"/>'


def header(title, sub):
    return [text(24, 36, title, 18, INK, weight="bold"), text(24, 60, sub, 13, INK2)]


def grid(x0, x1, y_of, ticks, fmt):
    out = []
    for t in ticks:
        y = y_of(t)
        out.append(f'<line x1="{x0}" x2="{x1}" y1="{y:.1f}" y2="{y:.1f}" stroke="{GRID}" stroke-width="1"/>')
        out.append(text(x0 - 8, y + 4, fmt(t), 12, INK2, "end"))
    return out


def box(x, y, w, h, lines, fill=GRAY_TINT, stroke=GRAY_LINE, size=14, bold_first=True):
    out = [f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="8" fill="{fill}" stroke="{stroke}" stroke-width="1.5"/>']
    n = len(lines)
    top = y + h / 2 - (n - 1) * (size + 4) / 2 + size * 0.35
    for i, s in enumerate(lines):
        out.append(text(x + w / 2, top + i * (size + 4), s, size if i == 0 else size - 2,
                        INK if i == 0 else INK2, "middle", "bold" if (i == 0 and bold_first) else "normal"))
    return out


def arrow(x1, y1, x2, y2, color=INK2):
    return (f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{color}" stroke-width="2" '
            f'marker-end="url(#ah)"/>')


DEFS = ('<defs><marker id="ah" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" '
        f'orient="auto-start-reverse"><path d="M0,0 L10,5 L0,10 z" fill="{INK2}"/></marker></defs>')


def k(v):
    return f"{v:,}"


# 1. 두 경로 -------------------------------------------------------------------
def fig_paths():
    W, H = 800, 390
    b = [DEFS] + header("두 경로", "같은 자료로 같은 일을 시키고, 직접 호출을 기준선 삼아 에이전트를 잰다")
    # 직접 호출
    b.append(text(24, 130, "직접 호출", 15, INK, weight="bold"))
    b.append(text(24, 150, "(기준선)", 12, INK2))
    b += box(130, 100, 170, 64, ["자료", "코드가 수집·추출"])
    b.append(arrow(300, 132, 356, 132))
    b += box(360, 100, 170, 64, ["모델 1번", "도구 없음"], BLUE_TINT, BLUE)
    b.append(arrow(530, 132, 586, 132))
    b += box(590, 100, 170, 64, ["보고서"])
    # 에이전트
    b.append(text(24, 250, "에이전트", 15, INK, weight="bold"))
    b += box(130, 220, 170, 64, ["자료", "코드가 수집·추출"])
    b.append(arrow(300, 252, 356, 252))
    b += box(360, 220, 170, 64, ["모델 여러 번", "앞 대화를 다시 보냄"], BLUE_TINT, BLUE)
    b.append(arrow(530, 252, 586, 252))
    b += box(590, 220, 170, 64, ["보고서", "+ 적합도 호출"])
    # 도구 고리: 모델 아래에 두고 오가는 화살표
    b += box(340, 320, 210, 40, ["도구: 문서 검색·읽기, 웹 검색"], ORANGE_TINT, ORANGE, size=13, bold_first=False)
    b.append(arrow(420, 286, 420, 316))
    b.append(arrow(470, 318, 470, 288))
    b.append(text(560, 345, "필요할 때마다 반복", 12, INK2))
    (OUT / "01-two-paths.svg").write_text(svg(W, H, b), encoding="utf-8")


# 2. 입력 누적 -------------------------------------------------------------------
V7_30270 = [4614, 6708, 11927, 10778, 11483, 12827, 14971, 16289, 15996, 15727, 17788, 18052, 20833]
V8_30270 = [37735]


def fig_accumulation():
    W, H = 880, 400
    b = header("같은 문서를 매번 다시 보낸다",
               "공고 하나(30270) 분석의 호출별 입력 토큰. 튜닝 3 시점(1회)과 튜닝 4(같은 공고, 1회)")
    x0, y0, y1 = 80, 110, 330   # 그래프 영역 위·아래
    top = 40000
    y_of = lambda v: y1 - (y1 - y0) * v / top
    b += grid(x0, 840, y_of, [0, 10000, 20000, 30000, 40000], lambda t: f"{t // 1000}k" if t else "0")
    # 왼쪽 패널: 13번
    bw, gap = 30, 8
    for i, v in enumerate(V7_30270):
        x = x0 + 20 + i * (bw + gap)
        b.append(bar(x, y_of(v), bw, y1 - y_of(v), BLUE))
        b.append(text(x + bw / 2, y1 + 18, str(i + 1), 11, INK2, "middle"))
    left_end = x0 + 20 + len(V7_30270) * (bw + gap)
    b.append(text(x0 + 20 + bw / 2, y_of(V7_30270[0]) - 8, k(V7_30270[0]), 12, INK, "middle"))
    xl = x0 + 20 + 12 * (bw + gap) + bw / 2
    b.append(text(xl, y_of(V7_30270[-1]) - 8, k(V7_30270[-1]), 12, INK, "middle"))
    b.append(text((x0 + left_end) / 2, y1 + 40, "튜닝 3: 모델 13번 호출(호출 순서)", 13, INK, "middle", "bold"))
    b.append(text((x0 + left_end) / 2, y1 + 58, f"입력 합계 {k(sum(V7_30270))}토큰", 13, INK2, "middle"))
    # 오른쪽 패널: 1번
    xr = 680
    b.append(f'<line x1="{left_end + 40}" x2="{left_end + 40}" y1="{y0 - 10}" y2="{y1 + 60}" stroke="{GRID}" stroke-width="1"/>')
    b.append(bar(xr, y_of(V8_30270[0]), 60, y1 - y_of(V8_30270[0]), BLUE))
    b.append(text(xr + 30, y_of(V8_30270[0]) - 8, k(V8_30270[0]), 12, INK, "middle"))
    b.append(text(xr + 30, y1 + 18, "1", 11, INK2, "middle"))
    b.append(text(xr + 30, y1 + 40, "튜닝 4: 1번 호출", 13, INK, "middle", "bold"))
    b.append(text(xr + 30, y1 + 58, f"입력 합계 {k(sum(V8_30270))}토큰", 13, INK2, "middle"))
    b.append(text(x0 - 8, y0 - 18, "입력 토큰", 12, INK2, "end"))
    (OUT / "02-input-accumulation.svg").write_text(svg(W, H + 20, b), encoding="utf-8")


# 3. 튜닝 단계별 토큰 -------------------------------------------------------------
STAGES = [("출발점", 663254, ""), ("튜닝 1", 382536, "제한 600초"), ("튜닝 2", 470597, "도구 결과 줄이기"),
          ("튜닝 3", 343280, "도구 보정·목차"), ("튜닝 4", 170977, "근거 미리 모으기")]


def fig_tuning():
    W, H = 880, 420
    b = header("에이전트 토큰: 66만 → 17만",
               "입찰공고 2건 처리에 쓴 에이전트 토큰(입력 + 출력). 튜닝 4는 3회 평균, 나머지는 1회")
    x0, y0, y1 = 90, 100, 330
    top = 700000
    y_of = lambda v: y1 - (y1 - y0) * v / top
    b += grid(x0, 850, y_of, [0, 200000, 400000, 600000], lambda t: f"{t // 10000}만" if t else "0")
    bw, step = 92, 150
    for i, (name, v, note) in enumerate(STAGES):
        x = x0 + 40 + i * step
        b.append(bar(x, y_of(v), bw, y1 - y_of(v), BLUE))
        b.append(text(x + bw / 2, y_of(v) - 10, k(v), 13, INK, "middle", "bold"))
        b.append(text(x + bw / 2, y1 + 22, name, 14, INK, "middle", "bold"))
        b.append(text(x + bw / 2, y1 + 42, note, 12, INK2, "middle"))
        if name == "튜닝 2":
            b.append(text(x + bw / 2, y_of(v) - 30, "▲ 나빠짐", 12, INK2, "middle"))
    (OUT / "03-tuning-tokens.svg").write_text(svg(W, H, b), encoding="utf-8")


# 4. 튜닝 4 전후 구조 --------------------------------------------------------------
def fig_before_after():
    W, H = 880, 360
    b = [DEFS] + header("튜닝 4: 모델이 찾던 일을 코드로 옮겼다",
                        "공고 하나를 분석하는 흐름. 호출 수와 입력은 튜닝 3·4 측정값")
    b.append(text(24, 120, "튜닝 3까지", 15, INK, weight="bold"))
    b += box(140, 92, 200, 64, ["모델 ⇄ 도구 반복", "공고당 6~13번 호출"], BLUE_TINT, BLUE)
    b.append(arrow(340, 124, 386, 124))
    b += box(390, 92, 220, 64, ["모델이 보고서를 직접 씀", "자유 형식 Markdown"], BLUE_TINT, BLUE)
    b.append(arrow(610, 124, 656, 124))
    b += box(660, 92, 196, 64, ["보고서", "핵심 사실 6~7개 누락"])
    b.append(text(140, 178, "앞 대화와 도구 결과를 매번 다시 보낸다 → 입력이 호출마다 불어남", 12, INK2))

    b.append(text(24, 260, "튜닝 4", 15, INK, weight="bold"))
    b += box(140, 232, 170, 64, ["코드가 근거 수집", "공고당 약 44,000자"])
    b.append(arrow(310, 264, 346, 264))
    b += box(350, 232, 170, 64, ["모델 1~2번", "도구는 최대 3번"], BLUE_TINT, BLUE)
    b.append(arrow(520, 264, 556, 264))
    b += box(560, 232, 140, 64, ["정해진 칸", "JSON으로 답"], BLUE_TINT, BLUE)
    b.append(arrow(700, 264, 726, 264))
    b += box(730, 232, 126, 64, ["코드가", "보고서 생성"])
    b.append(text(140, 318, "토큰 −50%, 3회 모두 핵심 사실 누락 0", 12, INK2))
    (OUT / "04-before-after.svg").write_text(svg(W, H, b), encoding="utf-8")


# 5. 최종 비교: 입력·출력 쌓기 -------------------------------------------------------
FINAL = [("A", "직접 호출", 35598, 16990, 52588), ("A", "에이전트", 94023, 15227, 109250),
         ("B", "직접 호출", 36176, 16225, 52401), ("B", "에이전트", 106028, 13520, 119547)]


def fig_final():
    W, H = 880, 440
    b = header("최종 비교: 차이는 입력에서 난다",
               "공고별 평균 토큰(3회). 사람이 채팅으로 묻는 방식의 직접 호출 vs 튜닝된 에이전트")
    # 범례
    b.append(f'<rect x="24" y="78" width="12" height="12" rx="2" fill="{BLUE}"/>')
    b.append(text(42, 89, "입력", 13, INK))
    b.append(f'<rect x="86" y="78" width="12" height="12" rx="2" fill="{ORANGE}"/>')
    b.append(text(104, 89, "출력", 13, INK))
    x0, y0, y1 = 90, 120, 350
    top = 130000
    y_of = lambda v: y1 - (y1 - y0) * v / top
    b += grid(x0, 850, y_of, [0, 40000, 80000, 120000], lambda t: f"{t // 1000}k" if t else "0")
    bw = 96
    xs = [150, 280, 500, 630]
    for (notice, path, inp, outp, total), x in zip(FINAL, xs):
        yi = y_of(inp)
        b.append(rect(x, yi, bw, y1 - yi, BLUE))                       # 입력(아래)
        yo = y_of(inp + outp)
        b.append(bar(x, yo, bw, (yi - 2) - yo, ORANGE))                # 출력(위), 2px 간격
        b.append(text(x + bw / 2, yo - 10, k(total), 13, INK, "middle", "bold"))
        b.append(text(x + bw / 2, (yi + y1) / 2 + 5, k(inp), 12, SURF, "middle"))
        b.append(text(x + bw / 2, (yo + yi) / 2 + 4, k(outp), 12, INK, "middle"))
        b.append(text(x + bw / 2, y1 + 22, path, 13, INK, "middle"))
    b.append(text((xs[0] + xs[1] + bw) / 2, y1 + 46, "공고 A", 14, INK, "middle", "bold"))
    b.append(text((xs[2] + xs[3] + bw) / 2, y1 + 46, "공고 B", 14, INK, "middle", "bold"))
    (OUT / "05-final-tokens.svg").write_text(svg(W, H, b), encoding="utf-8")


for f in (fig_paths, fig_accumulation, fig_tuning, fig_before_after, fig_final):
    f()
print("ok", sorted(p.name for p in OUT.glob("*.svg")))
