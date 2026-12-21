"""v10 반복 측정: 사람 방식 직접 호출과 8081 에이전트를 입찰 추천·기술 조사 두 작업에서 회차마다 순서를 바꿔 실행한다.

실행 전 조건 (하나라도 어기면 시작하지 않는다):
  - inkling_v10.py check 결과(limits.json)에서 모델 최대 길이(max_model_len)를 확인했다.
  - 고른 입력 정책(--input)의 모든 공고 요청과 기술 조사 요청이 "입력 + 출력 여유분 <= 최대 길이"를 만족한다.
  - 입력 정책은 사용자 확인을 거친 값이다. 기본값이 없으므로 직접 넘겨야 한다.
  - 기술 조사 에이전트용 TAVILY_API_KEY가 환경에 있다 (--skip-research면 기술 조사를 빼고 입찰만 돈다).

회차마다 캡처 프록시(8999)와 8081 앱을 새로 띄운다.
  홀수 회차: 입찰 직접 → 기술 조사 직접 → 입찰 에이전트 → 기술 조사 에이전트
  짝수 회차: 입찰 에이전트 → 기술 조사 에이전트 → 입찰 직접 → 기술 조사 직접
단계마다 모델 서버가 한가해질 때까지(실행 중 요청 1개 이하, 대기 0개가 1분간 유지) 기다리고, 측정 중 부하를 15초마다 기록한다.

진행 기록: 단계가 시작·끝날 때마다 reports/inkling-comparison-v10/status.json을 고치고 progress.md를 다시 만든다.
--tag를 주면 회차 이름이 <tag>-r<n>이 되고, 이전 기록(status.json)에 이어 붙인다 (예: 다른 입력 정책의 보조 회차).
--only를 주면 그 단계만 돈다. 쉼표로 여럿을 주면 회차별 교대 순서는 지킨다 (예: --only bids-agent, --only research-direct,research-agent).
앱의 관심·제외 키워드는 inkling_v10.PROFILE을 앱 출력 폴더의 keywords.json으로 넣어 직접 호출과 같게 맞춘다.
회차가 끝나면 표준 출력에 "RUN n/N DONE" 줄을 찍는다 (모니터가 이 줄을 보고 사용자에게 알린다).

사용 (먼저 gradlew bootJar, check로 limits.json 생성):
  JAVA21=<Java 21 java> TAVILY_API_KEY=... python scripts/run_inkling_v10.py 3 --check <check 폴더> --input <정책>
"""
import argparse
import json
import os
import shutil
import subprocess
import sys
import threading
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

import requests

from inkling_v10 import PROFILE

ROOT = Path(__file__).resolve().parents[1]
JAR = Path(os.getenv("BID_AGENT_JAR", ROOT / "build" / "libs" / "research-agent-0.0.1-SNAPSHOT.jar"))
JAVA = os.getenv("JAVA21", "java")
KST = timezone(timedelta(hours=9))
BASE = ROOT / "reports" / "inkling-comparison-v10"
SCRIPT = "scripts/inkling_v10.py"
METRICS = os.getenv("LOCAL_LLM_BASE_URL", "http://192.168.200.230:8002/v1").rstrip("/")
METRICS = (METRICS[:-3] if METRICS.endswith("/v1") else METRICS) + "/metrics"
IDLE_MAX_RUNNING, IDLE_SAMPLES, IDLE_INTERVAL, IDLE_MAX_WAIT = 1, 3, 20, 12 * 3600


def preflight(check_dir, policy, research):
    limits = json.loads((check_dir / "limits.json").read_text(encoding="utf-8"))
    if not limits.get("maxModelLen"):
        sys.exit(f"모델 최대 길이를 확인하지 못했습니다({limits.get('source')}). 서버가 켜진 뒤 check를 다시 실행하세요.")
    items = {bid: e["policies"][policy] for bid, e in limits["notices"].items()}
    if research:
        items |= {f"기술 조사 {mode}": p for mode, p in limits["research"].items()}
    over = [f"{name}: 입력 {p['promptTokens']:,} + 여유 {limits['outputReserve']:,}" for name, p in items.items() if not p["fits"]]
    if over:
        sys.exit(f"최대 길이 {limits['maxModelLen']:,}토큰을 넘는 요청이 있습니다 ({policy}): " + "; ".join(over))
    estimated = [name for name, p in items.items() if p["tokenSource"] != "server"]
    if estimated:
        print(f"주의: {', '.join(estimated)}의 입력 토큰은 서버가 아니라 글자 수로 추정한 값입니다.", flush=True)
    if research and not os.getenv("TAVILY_API_KEY"):
        sys.exit("TAVILY_API_KEY가 없습니다. 기술 조사 에이전트는 웹 검색이 필요합니다 (입찰만 돌리려면 --skip-research).")
    return limits


def server_load():
    try:
        text = requests.get(METRICS, timeout=5).text
    except requests.RequestException:
        return None
    values = {}
    for line in text.splitlines():
        for key in ("vllm:num_requests_running{", "vllm:num_requests_waiting{", "vllm:generation_tokens_total{"):
            if line.startswith(key):
                values[key] = float(line.rsplit(" ", 1)[1])
    if len(values) < 3:
        return None
    return (int(values["vllm:num_requests_running{"]), int(values["vllm:num_requests_waiting{"]),
            values["vllm:generation_tokens_total{"])


def wait_idle(label):
    start, streak = time.time(), 0
    print(f"   {label}: 서버 유휴 대기", flush=True)
    while time.time() - start < IDLE_MAX_WAIT:
        load = server_load()
        streak = streak + 1 if load and load[0] <= IDLE_MAX_RUNNING and load[1] == 0 else 0
        if streak >= IDLE_SAMPLES:
            waited = time.time() - start
            print(f"   {label}: 유휴 확인 ({waited:.0f}초 대기)", flush=True)
            return {"waitedSec": round(waited), "timedOut": False}
        time.sleep(IDLE_INTERVAL)
    print(f"   {label}: {IDLE_MAX_WAIT}초 동안 유휴 상태가 아니어서 그대로 진행", flush=True)
    return {"waitedSec": IDLE_MAX_WAIT, "timedOut": True}


class LoadRecorder(threading.Thread):
    """측정 중 서버 부하를 15초마다 load.tsv에 기록하고 경로별로 요약한다."""

    def __init__(self, path):
        super().__init__(daemon=True)
        self.path, self.stop_event, self.samples, self.phase = path, threading.Event(), [], None
        path.write_text("time\tphase\trunning\twaiting\tgenTokensTotal\n", encoding="utf-8")

    def run(self):
        while not self.stop_event.is_set():
            load = server_load()
            if load:
                self.samples.append((time.time(), self.phase, *load))
                with open(self.path, "a", encoding="utf-8") as out:
                    out.write(f"{datetime.now(KST):%H:%M:%S}\t{self.phase}\t{load[0]}\t{load[1]}\t{load[2]:.0f}\n")
            self.stop_event.wait(15)

    def summary(self, phase):
        rows = [s for s in self.samples if s[1] == phase]
        if len(rows) < 2:
            return {"samples": len(rows)}
        return {"samples": len(rows), "maxRunning": max(r[2] for r in rows), "maxWaiting": max(r[3] for r in rows),
                "serverTokPerSec": round((rows[-1][4] - rows[0][4]) / (rows[-1][0] - rows[0][0]), 1)}


def wait_http(url, timeout=180):
    end = time.time() + timeout
    while time.time() < end:
        try:
            if requests.get(url, timeout=5).status_code < 500:
                return
        except requests.RequestException:
            pass
        time.sleep(2)
    raise TimeoutError(url)


def call(log, args):
    log.write(f"$ {' '.join(map(str, args))}\n")
    log.flush()
    code = subprocess.call([sys.executable, *map(str, args)], cwd=ROOT, stdout=log, stderr=subprocess.STDOUT)
    log.write(f"exit={code}\n")
    log.flush()
    return code


STEPS = {"bids": ("bids-direct", "bids-agent"), "research": ("research-direct", "research-agent")}


def order_of(r, research):
    tasks = ["bids", "research"] if research else ["bids"]
    direct = [STEPS[t][0] for t in tasks]
    agent = [STEPS[t][1] for t in tasks]
    return direct + agent if r % 2 == 1 else agent + direct


def now_text():
    return datetime.now(KST).strftime("%m-%d %H:%M:%S")


class Status:
    """status.json을 고치고 progress.md를 다시 만든다. 기록 실패가 측정을 멈추지 않게 한다."""

    def __init__(self, append):
        BASE.mkdir(parents=True, exist_ok=True)
        path = BASE / "status.json"
        self.data = json.loads(path.read_text(encoding="utf-8")) if append and path.exists() else {"runs": {}}

    def save(self):
        (BASE / "status.json").write_text(json.dumps(self.data, ensure_ascii=False, indent=2), encoding="utf-8")
        result = subprocess.run([sys.executable, SCRIPT, "progress", str(BASE)], cwd=ROOT, capture_output=True, text=True)
        if result.returncode:
            print(f"   progress.md 갱신 실패: {result.stderr.strip()[-300:]}", flush=True)


def step_args(step, run, bids, check_dir, policy):
    common = ["--out", run, "--check", check_dir]
    if step == "bids-direct":
        return [SCRIPT, step, *common, "--input", policy]
    if step == "bids-agent":
        return [SCRIPT, step, *common, "--analysis-dir", bids]
    return [SCRIPT, step, *common]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("repeats", type=int)
    parser.add_argument("--check", type=Path, required=True, help="inkling_v10.py check 출력 폴더")
    parser.add_argument("--input", choices=("full", "agent-size"), required=True, help="사용자가 정한 입력 정책")
    parser.add_argument("--skip-research", action="store_true", help="기술 조사를 빼고 입찰만 측정")
    parser.add_argument("--tag", default="", help="회차 이름 앞에 붙일 말. 주면 이전 진행 기록에 이어 붙인다")
    parser.add_argument("--only", type=lambda v: [x.strip() for x in v.split(",") if x.strip()],
                        help="이 단계만 돌린다 (예: 앱을 고친 뒤 에이전트만 다시 측정)")
    args = parser.parse_args()
    known = {s for pair in STEPS.values() for s in pair}
    if args.only and not set(args.only) <= known:
        sys.exit(f"--only에 모르는 단계가 있습니다: {sorted(set(args.only) - known)} (가능: {sorted(known)})")
    research = not args.skip_research
    check_dir = args.check.resolve()
    preflight(check_dir, args.input, research)
    if not JAR.is_file():
        sys.exit(f"앱 jar가 없습니다: {JAR} (gradlew bootJar)")

    stamp = datetime.now(KST).strftime("%Y%m%d-%H%M%S")
    status = Status(append=bool(args.tag))
    key = lambda r: f"{args.tag}-r{r}" if args.tag else f"r{r}"
    for r in range(1, args.repeats + 1):
        run = BASE / f"{stamp}-{key(r)}"
        status.data["runs"][key(r)] = {"order": [s for s in order_of(r, research) if not args.only or s in args.only], "input": args.input, "state": "대기",
                                       "dir": str(run), "steps": {}}
    status.save()
    print(f"진행 기록: {BASE / 'progress.md'}", flush=True)

    runs = []
    for r in range(1, args.repeats + 1):
        run, entry = BASE / f"{stamp}-{key(r)}", status.data["runs"][key(r)]
        bids = ROOT / "reports" / f"compare-bids-v10-{key(r)}"
        if bids.exists():
            shutil.rmtree(bids)
        bids.mkdir(parents=True)
        (bids / "keywords.json").write_text(json.dumps(PROFILE, ensure_ascii=False), encoding="utf-8")
        run.mkdir(parents=True)
        order = entry["order"]
        (run / "run-order.json").write_text(json.dumps({"order": order, "input": args.input, "check": str(check_dir)}),
                                            encoding="utf-8")
        print(f"== run {r}/{args.repeats} ({' -> '.join(order)}, input={args.input}): {run}", flush=True)
        entry.update(state="running", startedAt=now_text())
        status.save()
        proxy_log = open(run / "proxy.log", "w", encoding="utf-8")
        app_log = open(run / "app-8081.log", "w", encoding="utf-8")
        proxy = subprocess.Popen([sys.executable, "scripts/inkling_capture_proxy.py", "--out", str(run / "model-calls"),
                                  "--port", "8999"], cwd=ROOT, stdout=proxy_log, stderr=subprocess.STDOUT)
        app = subprocess.Popen([JAVA, "-jar", str(JAR), "--server.port=8081", "--spring.profiles.active=local-llm",
                                "--spring.ai.openai.base-url=http://127.0.0.1:8999/v1",
                                f"--research.bid.output-dir=reports/compare-bids-v10-{key(r)}",
                                "--research.agent.timeout=1200s", "--research.bid.enabled=false",
                                "--research.trend.enabled=false"], cwd=ROOT, stdout=app_log, stderr=subprocess.STDOUT)
        recorder = LoadRecorder(run / "load.tsv")
        failed = []
        try:
            wait_http("http://127.0.0.1:8081/actuator/health")
            recorder.start()
            with open(run / "run.log", "w", encoding="utf-8") as log:
                for step in order:
                    entry["current"] = step
                    entry["steps"][step] = {"startedAt": now_text()}
                    status.save()
                    recorder.phase = f"idle-wait-{step}"
                    gate = wait_idle(step)
                    recorder.phase = step
                    code = call(log, step_args(step, run, bids, check_dir, args.input))
                    recorder.phase = None
                    with open(run / "summarize.log", "a", encoding="utf-8") as slog:
                        call(slog, [SCRIPT, "summarize", run])
                    entry["steps"][step].update(exit=code, finishedAt=now_text(), idleWaitSec=gate["waitedSec"],
                                                load=recorder.summary(step))
                    status.save()
                    if code:
                        failed.append(step)
                    print(f"   {step} exit={code} load={json.dumps(entry['steps'][step]['load'])}", flush=True)
        except Exception as error:  # 앱이 안 뜨는 등: 기록을 남기고 다음 회차로 가지 않는다
            entry.update(state=f"중단: {type(error).__name__}: {error}", finishedAt=now_text())
            status.save()
            raise
        finally:
            recorder.stop_event.set()
            (run / "load-summary.json").write_text(json.dumps(entry["steps"], ensure_ascii=False, indent=2),
                                                   encoding="utf-8")
            app.terminate()
            proxy.terminate()
            for p in (app, proxy):
                try:
                    p.wait(timeout=30)
                except subprocess.TimeoutExpired:
                    p.kill()
            proxy_log.close()
            app_log.close()
        entry.pop("current", None)
        entry.update(state="완료" if not failed else f"완료 (실패 단계: {', '.join(failed)})", finishedAt=now_text())
        status.save()
        runs.append(run)
        print(f"RUN {r}/{args.repeats} ({key(r)}) DONE {'ok' if not failed else 'failed=' + ','.join(failed)} -> {BASE / 'progress.md'}",
              flush=True)
    suffix = f"-{args.tag}" if args.tag else ""
    (BASE / f"latest-runs{suffix}.txt").write_text("\n".join(map(str, runs)) + "\n", encoding="utf-8")
    subprocess.call([sys.executable, SCRIPT, "aggregate", *map(str, runs), "--out",
                     str(BASE / f"aggregate{suffix}" if args.tag else BASE)], cwd=ROOT)
    status.save()
    print("ALL DONE", flush=True)


if __name__ == "__main__":
    main()
