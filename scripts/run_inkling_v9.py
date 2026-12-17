"""v9 반복 측정: 같은 과제·같은 입력의 직접 경로(direct-matched)와 8081 에이전트를 회차마다 순서를 바꿔 실행한다.

회차마다 캡처 프록시(8999)와 8081 앱을 새로 띄운다. 홀수 회차는 직접 → 에이전트, 짝수 회차는 에이전트 → 직접 순서다.
서버 생성 속도가 시간에 따라 달라지므로 실행 순서를 고정하면 그 영향이 한쪽 경로에만 쌓인다.

모델 서버는 다른 사용자와 함께 쓰므로, 경로마다 시작하기 전에 서버가 한가해질 때까지(실행 중 요청 1개 이하, 대기 0개가
1분간 유지) 기다린다. 측정 중에는 vLLM /metrics를 15초마다 기록해(load.tsv) 경로별 부하를 load-summary.json에 남긴다.

사용 (먼저 gradlew bootJar, 템플릿은 compare_inkling_v9.py templates로 생성):
  JAVA21=<Java 21 java 실행 파일> python scripts/run_inkling_v9.py 3
"""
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

ROOT = Path(__file__).resolve().parents[1]
JAR = Path(os.getenv("BID_AGENT_JAR", ROOT / "build" / "libs" / "research-agent-0.0.1-SNAPSHOT.jar"))
JAVA = os.getenv("JAVA21", "java")
KST = timezone(timedelta(hours=9))
REPEATS = int(sys.argv[1]) if len(sys.argv) > 1 else 3
BASE = ROOT / "reports" / "inkling-comparison-v9"
TEMPLATES = BASE / "templates.json"
METRICS = os.getenv("LOCAL_LLM_BASE_URL", "http://192.168.200.230:8002/v1").removesuffix("/v1") + "/metrics"
IDLE_MAX_RUNNING = 1
IDLE_SAMPLES = 3
IDLE_INTERVAL = 20
IDLE_MAX_WAIT = 12 * 3600


def server_load():
    """vLLM 서버 전체의 (실행 중 요청 수, 대기 요청 수, 누적 생성 토큰). 읽지 못하면 None."""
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
    """서버가 한가해질 때까지 기다리고, 기다린 시간(초)과 시간 초과 여부를 돌려준다."""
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
                now = datetime.now(KST).strftime("%H:%M:%S")
                self.samples.append((time.time(), self.phase, *load))
                with open(self.path, "a", encoding="utf-8") as out:
                    out.write(f"{now}\t{self.phase}\t{load[0]}\t{load[1]}\t{load[2]:.0f}\n")
            self.stop_event.wait(15)

    def summary(self, phase):
        rows = [s for s in self.samples if s[1] == phase]
        if len(rows) < 2:
            return {"samples": len(rows)}
        return {"samples": len(rows), "maxRunning": max(r[2] for r in rows), "maxWaiting": max(r[3] for r in rows),
                "meanRunning": round(sum(r[2] for r in rows) / len(rows), 1),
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


def main():
    stamp = datetime.now(KST).strftime("%Y%m%d-%H%M%S")
    runs = []
    for r in range(1, REPEATS + 1):
        run = BASE / f"{stamp}-r{r}"
        bids = ROOT / "reports" / f"compare-bids-v9-r{r}"
        if bids.exists():
            shutil.rmtree(bids)
        run.mkdir(parents=True)
        order = ["direct", "agent"] if r % 2 == 1 else ["agent", "direct"]
        (run / "run-order.json").write_text(json.dumps({"order": order}), encoding="utf-8")
        print(f"== run {r} ({' -> '.join(order)}): {run}", flush=True)
        proxy_log = open(run / "proxy.log", "w", encoding="utf-8")
        app_log = open(run / "app-8081.log", "w", encoding="utf-8")
        proxy = subprocess.Popen([sys.executable, "scripts/inkling_capture_proxy.py", "--out", str(run / "model-calls"),
                                  "--port", "8999"], cwd=ROOT, stdout=proxy_log, stderr=subprocess.STDOUT)
        app = subprocess.Popen([JAVA, "-jar", str(JAR), "--server.port=8081", "--spring.profiles.active=local-llm",
                                "--spring.ai.openai.base-url=http://127.0.0.1:8999/v1",
                                f"--research.bid.output-dir=reports/compare-bids-v9-r{r}",
                                "--research.agent.timeout=1200s", "--research.bid.enabled=false",
                                "--research.trend.enabled=false"], cwd=ROOT, stdout=app_log, stderr=subprocess.STDOUT)
        recorder = LoadRecorder(run / "load.tsv")
        load_summary = {}
        try:
            wait_http("http://127.0.0.1:8081/actuator/health")
            recorder.start()
            with open(run / "run-bids.log", "w", encoding="utf-8") as log:
                for path in order:
                    recorder.phase = f"idle-wait-{path}"
                    gate = wait_idle(path)
                    recorder.phase = path
                    if path == "direct":
                        code = call(log, ["scripts/compare_inkling_v9.py", "direct-matched", "--out", run,
                                          "--templates", TEMPLATES])
                    else:
                        code = call(log, ["scripts/compare_inkling_v4.py", "bids-agent", "--out", run,
                                          "--analysis-dir", bids])
                    recorder.phase = None
                    load_summary[path] = {"idleGate": gate, "during": recorder.summary(path)}
                    print(f"   {path} exit={code} load={json.dumps(load_summary[path]['during'])}", flush=True)
                call(log, ["scripts/compare_inkling_v9.py", "verify", "--out", run, "--templates", TEMPLATES])
        finally:
            recorder.stop_event.set()
            (run / "load-summary.json").write_text(json.dumps(load_summary, indent=2), encoding="utf-8")
            app.terminate()
            proxy.terminate()
            for p in (app, proxy):
                try:
                    p.wait(timeout=30)
                except subprocess.TimeoutExpired:
                    p.kill()
            proxy_log.close()
            app_log.close()
        if (run / "experiment.json").exists():
            shutil.move(run / "experiment.json", run / "experiment-bids.json")
        with open(run / "summary-console.json", "w", encoding="utf-8") as out:
            subprocess.call([sys.executable, "scripts/summarize_inkling_v4.py", str(run)], cwd=ROOT, stdout=out,
                            stderr=subprocess.STDOUT)
        runs.append(str(run))
    (BASE / "latest-runs.txt").write_text("\n".join(runs) + "\n", encoding="utf-8")
    print("done", flush=True)


if __name__ == "__main__":
    main()
