"""v9 반복 측정: 같은 과제·같은 입력의 직접 경로(direct-matched)와 8081 에이전트를 회차마다 순서를 바꿔 실행한다.

회차마다 캡처 프록시(8999)와 8081 앱을 새로 띄운다. 홀수 회차는 직접 → 에이전트, 짝수 회차는 에이전트 → 직접 순서다.
서버 생성 속도가 시간에 따라 달라지므로 실행 순서를 고정하면 그 영향이 한쪽 경로에만 쌓인다.

사용 (먼저 gradlew bootJar, 템플릿은 compare_inkling_v9.py templates로 생성):
  JAVA21=<Java 21 java 실행 파일> python scripts/run_inkling_v9.py 3
"""
import json
import os
import shutil
import subprocess
import sys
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
        try:
            wait_http("http://127.0.0.1:8081/actuator/health")
            with open(run / "run-bids.log", "w", encoding="utf-8") as log:
                for path in order:
                    if path == "direct":
                        code = call(log, ["scripts/compare_inkling_v9.py", "direct-matched", "--out", run,
                                          "--templates", TEMPLATES])
                    else:
                        code = call(log, ["scripts/compare_inkling_v4.py", "bids-agent", "--out", run,
                                          "--analysis-dir", bids])
                    print(f"   {path} exit={code}", flush=True)
                call(log, ["scripts/compare_inkling_v9.py", "verify", "--out", run, "--templates", TEMPLATES])
        finally:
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
