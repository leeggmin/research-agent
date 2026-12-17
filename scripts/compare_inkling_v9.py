"""v9: 직접 호출과 에이전트를 같은 과제·같은 입력으로 비교한다.

v8까지의 직접 경로는 두 공고를 묶은 추천 JSON만 만들었다. 에이전트는 공고별 상세 보고서와 적합도 평가를 만들었다. 과제와 입력이
달라 시간·토큰 차이를 에이전트 방식의 비용으로 읽을 수 없었다. v9의 직접 경로(direct-matched)는 에이전트가 실제로 보낸 요청을
그대로 쓰고, 다음 두 가지만 바꾼다.

  분석: 시스템 지침의 '# 도구 사용' 절을 "도구 없이 근거만으로 답한다"로 바꾸고, 도구 정의를 보내지 않는다.
        사용자 메시지(질문 + 미리 모은 근거)는 같다.
  적합도: 같은 지침·키워드·본문 앞부분·형식 지시를 쓰고, 보고서 자리에 직접 경로의 보고서를 넣는다.

보고서 Markdown은 BidReport.render와 같은 규칙으로 만든다. 두 경로의 차이는 "도구 보충 조회와 그에 따른 추가 모델 호출"만 남는다.

  templates       v8 회차의 에이전트 요청에서 공고별 분석·적합도 요청을 뽑아 템플릿으로 저장
  direct-matched  템플릿으로 공고별 분석 1회 + 적합도 1회 (캡처 프록시 경유)
  verify          같은 회차 에이전트의 분석 요청(지침·근거)과 적합도 형식이 템플릿과 같은지 확인
"""

import argparse
import json
import re
import time
from datetime import datetime
from pathlib import Path

import compare_inkling_v4 as v4

TOOL_SECTION = re.compile(r"# 도구 사용\r?\n.*?(?=\r?\n# )", re.S)
NO_TOOLS = "# 도구 사용\n도구는 사용할 수 없습니다. 주어진 근거만으로 답하고, 근거에서 확인하지 못한 값은 \"미확인\"으로 둡니다.\n"
ANSWER_LEAD = "도구 호출을 마치면 아래 구조의 JSON 객체 하나만 답합니다."
ANSWER_LEAD_NO_TOOLS = "아래 구조의 JSON 객체 하나만 답합니다."
REPORT_MARK = "[공고 분석 보고서]\n"
FORMAT_MARK = "Your response should be in JSON format."
MAX_REPORT_CHARS = 12_000  # LlmFitAssessor.MAX_REPORT_CHARS
BIDS = ["30270", "30266"]  # 에이전트 처리 순서(마감 임박 순)와 같다


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def body_of(path):
    data = read_json(path)
    return data.get("body", data)


def bid_of(text):
    m = re.search(r"bcIdx=(\d+)", text)
    return m.group(1) if m else None


# ---------------------------------------------------------------- templates

def templates(src_run, bids_dir, out_file):
    result = {}
    for req in sorted((src_run / "model-calls").glob("*-agent-bid-pipeline.request.json")):
        body = body_of(req)
        msgs = body["messages"]
        if len(msgs) != 2:
            continue  # 도구 결과가 붙은 후속 호출은 건너뛴다
        system, user = msgs[0]["content"], msgs[1]["content"]
        bid = bid_of(user)
        entry = result.setdefault(bid, {})
        if body.get("tools"):
            entry["analysis"] = {"system": system, "user": user}
        else:
            head, rest = user.split(REPORT_MARK, 1)
            agent_report = (bids_dir / f"{bid}.md").read_text(encoding="utf-8")
            shown = agent_report if len(agent_report) <= MAX_REPORT_CHARS else agent_report[:MAX_REPORT_CHARS] + "\n…(이하 생략)"
            idx = rest.index(FORMAT_MARK)
            block = rest[:idx]
            if not block.startswith(shown):
                raise ValueError(f"{bid}: 적합도 요청의 보고서 부분이 저장된 보고서와 다릅니다")
            sources = agent_report.split("## 실제 조회한 출처 (자동 기록)", 1)[1]
            title = re.search(r"<!-- title: (.*) -->", agent_report).group(1)
            url = re.search(r"> 공고: \[.*\]\((.*)\)", agent_report).group(1)
            entry["fit"] = {"system": system, "head": head + REPORT_MARK, "separator": block[len(shown):],
                            "format": rest[idx:], "sources": sources, "title": title, "url": url}
    for bid in BIDS:
        if set(result.get(bid, {})) != {"analysis", "fit"}:
            raise ValueError(f"{bid}: 분석·적합도 템플릿을 모두 찾지 못했습니다")
    out_file.parent.mkdir(parents=True, exist_ok=True)
    v4.save_json(out_file, {"source": str(src_run), "bids": result})
    print(f"templates: {out_file}")


def no_tools_system(system):
    newline = "\r\n" if "\r\n" in system else "\n"  # 지침 파일의 줄바꿈을 그대로 유지한다
    replaced, n = TOOL_SECTION.subn(lambda _: NO_TOOLS.replace("\n", newline), system)
    if n != 1 or ANSWER_LEAD not in replaced:
        raise ValueError("시스템 지침에서 도구 사용 절이나 답 형식 문장을 찾지 못했습니다")
    return replaced.replace(ANSWER_LEAD, ANSWER_LEAD_NO_TOOLS)


# ---------------------------------------------------------------- BidReport.render 이식

UNVERIFIED = "미확인"


def has(v):
    return v is not None and str(v).strip() != ""


def val(v):
    return str(v).strip() if has(v) else UNVERIFIED


def as_list(v):
    if v is None:
        return None
    if isinstance(v, list):
        return v
    return [v]  # ACCEPT_SINGLE_VALUE_AS_ARRAY


def items(v):
    return [str(x).strip() for x in (as_list(v) or []) if has(x)]


def as_text(v):
    if isinstance(v, (list, dict)):
        raise ValueError("문자열 자리에 목록·객체")  # Jackson도 해석에 실패한다
    return v


def parse_report(text):
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        return None
    try:
        return json.loads(re.sub(r",\s*([}\]])", r"\1", text[start:end + 1]))  # ALLOW_TRAILING_COMMA
    except ValueError:
        return None


def render(r):
    g = lambda o, k: as_text((o or {}).get(k))
    out = [f"# {val(g(r, 'title'))}\n\n"]
    s = r.get("snapshot") or {}
    out.append("## 한눈에 보기\n\n| 항목 | 내용 |\n| --- | --- |\n")
    for label, key in (("입찰공고번호", "noticeNumber"), ("사업금액", "budget"), ("추정가격", "estimatedPrice"),
                       ("사업기간", "period"), ("계약방법", "contractMethod"), ("제출 마감", "proposalDeadline"),
                       ("개찰·평가", "openingAndEvaluation"), ("공동계약", "jointContract"), ("하도급", "subcontract"),
                       ("발주 부서", "department")):
        cell = re.sub(r"\s*\n\s*", " ", val(g(s, key)).replace("|", "\\|"))
        out.append(f"| {label} | {cell} |\n")
    source(out, g(s, "source"))
    out.append("\n## 사업 개요\n\n")
    bullets(out, r.get("overview"))
    out.append("\n## 주요 과업\n\n")
    tasks = as_list(r.get("tasks"))
    if not tasks:
        out.append(f"- {UNVERIFIED}\n")
    else:
        for t in tasks:
            t = t or {}
            line = f"- **{val(as_text(t.get('area')))}**"
            if has(as_text(t.get("source"))):
                line += f" ({str(t['source']).strip()})"
            out.append(line + "\n")
            out.extend(f"  - {i}\n" for i in items(t.get("items")))
    if has(g(r, "requirementSummary")):
        out.append(f"\n요구사항: {str(r['requirementSummary']).strip()}\n")
    q = r.get("qualifications") or {}
    out.append("\n## 입찰 참가 자격 요건\n\n")
    for label, key in (("업종 등록", "industry"), ("기업 규모", "companySize"), ("인증·증명서", "certification"),
                       ("공동수급", "jointBid"), ("참여 제한", "restrictions")):
        out.append(f"- [ ] {label}: {val(g(q, key))}\n")
    out.extend(f"- [ ] {o}\n" for o in items(q.get("others")))
    source(out, g(q, "source"))
    e = r.get("evaluation") or {}
    out.append("\n## 제안서 평가 방법\n\n")
    out.append(f"- 평가 비율: {val(g(e, 'weights'))}\n")
    out.append(f"- 협상적격자: {val(g(e, 'negotiationThreshold'))}\n")
    out.append(f"- 평가 방식: {val(g(e, 'method'))}\n")
    out.extend(f"- {o}\n" for o in items(e.get("others")))
    source(out, g(e, "source"))
    sub = r.get("submission") or {}
    out.append("\n## 제출 서류와 일정\n\n")
    out.append(f"- 제출 순서: {val(g(sub, 'order'))}\n")
    for label, key in (("제출 서류", "documents"), ("일정", "schedule")):
        out.append(f"- {label}:\n")
        values = items(sub.get(key))
        out.extend([f"  - {UNVERIFIED}\n"] if not values else [f"  - {d}\n" for d in values])
    source(out, g(sub, "source"))
    out.append("\n## 유의 사항\n\n")
    bullets(out, r.get("cautions"))
    out.append("\n## 미확인 항목\n\n")
    unverified = items(r.get("unverified"))
    out.extend(["- 없음\n"] if not unverified else [f"- {u}\n" for u in unverified])
    return "".join(out)


def bullets(out, value):
    values = items(value)
    out.extend([f"- {UNVERIFIED}\n"] if not values else [f"- {v}\n" for v in values])


def source(out, value):
    if has(value):
        out.append(f"\n근거: {str(value).strip()}\n")


def to_markdown(text):
    report = parse_report(text)
    if report is not None:
        try:
            return render(report), True
        except (ValueError, AttributeError, TypeError):
            pass
    return "> **참고:** 모델 응답을 보고서 형식으로 해석하지 못해 응답을 그대로 싣습니다.\n\n" + text.strip(), False


# ---------------------------------------------------------------- direct-matched

def direct_matched(out, template_file):
    data = read_json(template_file)["bids"]
    v4.guard(out, "direct-matched-30270-analysis")
    timings = {"startedAtUtc": v4.now_utc(), "bids": {}}
    start_all = time.perf_counter()
    for bid in BIDS:
        t = data[bid]
        start = time.perf_counter()
        payload = {"model": v4.MODEL, "messages": [
            {"role": "system", "content": no_tools_system(t["analysis"]["system"])},
            {"role": "user", "content": t["analysis"]["user"]}]}
        v4.label(f"direct-matched-{bid}-analysis")
        print(f"direct-matched: {bid} analysis", flush=True)
        body, meta = v4.http(out, f"direct-matched-{bid}-analysis", "POST", v4.PROXY + "/v1/chat/completions", payload,
                             timeout=1800)
        text = body["choices"][0]["message"].get("content") or ""
        markdown, parsed = to_markdown(text)
        fit = t["fit"]
        seconds = (time.perf_counter() - start)
        header = (f"<!-- title: {fit['title']} -->\n> 공고: [{fit['title']}]({fit['url']})\n"
                  f"> 분석: {datetime.now(v4.nia_scan.KST).strftime('%Y-%m-%d %H:%M')} (Asia/Seoul) · 상태: COMPLETED · "
                  f"runId: direct-matched · 모델 호출 1회 · 도구 호출 0회 · 소요 {seconds:.0f}초\n\n")
        report = header + markdown.strip() + "\n\n---\n\n## 실제 조회한 출처 (자동 기록)" + fit["sources"]
        (out / f"bid-{bid}-direct-matched.report.md").write_text(report, encoding="utf-8")

        shown = report if len(report) <= MAX_REPORT_CHARS else report[:MAX_REPORT_CHARS] + "\n…(이하 생략)"
        fit_payload = {"model": v4.MODEL, "messages": [
            {"role": "system", "content": fit["system"]},
            {"role": "user", "content": fit["head"] + shown + fit["separator"] + fit["format"]}]}
        v4.label(f"direct-matched-{bid}-fit")
        print(f"direct-matched: {bid} fit", flush=True)
        fit_body, fit_meta = v4.http(out, f"direct-matched-{bid}-fit", "POST", v4.PROXY + "/v1/chat/completions",
                                     fit_payload, timeout=900)
        fit_text = fit_body["choices"][0]["message"].get("content") or ""
        fit_json = parse_report(fit_text)
        timings["bids"][bid] = {"analysisMs": meta["durationMs"], "fitMs": fit_meta["durationMs"],
                                "totalMs": round((time.perf_counter() - start) * 1000), "reportParsed": parsed,
                                "fitScore": (fit_json or {}).get("fitScore"), "fitSummary": (fit_json or {}).get("summary")}
    timings["totalMs"] = round((time.perf_counter() - start_all) * 1000)
    v4.save_json(out / "direct-matched-timing.json", timings)
    print(json.dumps({b: {k: v for k, v in x.items() if k != "fitSummary"} for b, x in timings["bids"].items()},
                     ensure_ascii=False), flush=True)


# ---------------------------------------------------------------- verify

def verify(out, template_file):
    data = read_json(template_file)["bids"]
    found = {}
    for req in sorted((out / "model-calls").glob("*-agent-bid-pipeline.request.json")):
        body = body_of(req)
        msgs = body["messages"]
        if len(msgs) != 2:
            continue
        system, user = msgs[0]["content"], msgs[1]["content"]
        bid = bid_of(user)
        if body.get("tools"):
            t = data[bid]["analysis"]
            found.setdefault(bid, {})["analysis"] = {"systemSame": system == t["system"], "userSame": user == t["user"]}
        else:
            t = data[bid]["fit"]
            found.setdefault(bid, {})["fit"] = {"systemSame": system == t["system"],
                                                "headSame": user.startswith(t["head"]),
                                                "formatSame": user.endswith(t["format"])}
    v4.save_json(out / "verify-matched-inputs.json", found)
    print("verify:", json.dumps(found, ensure_ascii=False), flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["templates", "direct-matched", "verify"])
    parser.add_argument("--out", type=Path, help="회차 폴더 (direct-matched, verify) 또는 템플릿 파일 (templates)")
    parser.add_argument("--templates", type=Path, default=Path("reports/inkling-comparison-v9/templates.json"))
    parser.add_argument("--from-run", type=Path, help="templates: 템플릿을 뽑을 v8 회차 폴더")
    parser.add_argument("--bids-dir", type=Path, help="templates: 그 회차의 8081 입찰 출력 폴더")
    args = parser.parse_args()
    if args.command == "templates":
        templates(args.from_run.resolve(), args.bids_dir.resolve(), (args.out or args.templates).resolve())
    elif args.command == "direct-matched":
        direct_matched(args.out.resolve(), args.templates.resolve())
    else:
        verify(args.out.resolve(), args.templates.resolve())


if __name__ == "__main__":
    main()
