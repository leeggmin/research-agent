"""입찰 경로(직접·에이전트) 반복 측정. 회차마다 캡처 프록시(8999)와 8081 앱을 새로 띄운다.

사용 (먼저 gradlew bootJar):
  JAVA21=<Java 21 java 실행 파일> python scripts/run_inkling_bids_repeat.py 3 [출력 폴더 이름]
회차별 결과는 reports/<출력 폴더>/<시각>-r<n>, 8081의 입찰 출력은 reports/compare-bids-<출력 폴더>-r<n>에 쓴다.
"""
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
NAME = sys.argv[2] if len(sys.argv) > 2 else "inkling-comparison-v8"
BASE = ROOT / "reports" / NAME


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


def main():
    BASE.mkdir(parents=True, exist_ok=True)
    stamp = datetime.now(KST).strftime("%Y%m%d-%H%M%S")
    runs = []
    for r in range(1, REPEATS + 1):
        run = BASE / f"{stamp}-r{r}"
        bids = ROOT / "reports" / f"compare-bids-{NAME}-r{r}"
        if bids.exists():
            shutil.rmtree(bids)
        run.mkdir(parents=True)
        print(f"== run {r}: {run}", flush=True)
        proxy_log = open(run / "proxy.log", "w", encoding="utf-8")
        app_log = open(run / "app-8081.log", "w", encoding="utf-8")
        proxy = subprocess.Popen([sys.executable, "scripts/inkling_capture_proxy.py", "--out", str(run / "model-calls"),
                                  "--port", "8999"], cwd=ROOT, stdout=proxy_log, stderr=subprocess.STDOUT)
        app = subprocess.Popen([JAVA, "-jar", str(JAR), "--server.port=8081", "--spring.profiles.active=local-llm",
                                "--spring.ai.openai.base-url=http://127.0.0.1:8999/v1",
                                f"--research.bid.output-dir=reports/compare-bids-{NAME}-r{r}",
                                "--research.agent.timeout=1200s", "--research.bid.enabled=false",
                                "--research.trend.enabled=false"], cwd=ROOT, stdout=app_log, stderr=subprocess.STDOUT)
        try:
            wait_http("http://127.0.0.1:8081/actuator/health")
            with open(run / "run-bids.log", "w", encoding="utf-8") as log:
                code = subprocess.call([sys.executable, "scripts/compare_inkling_v4.py", "bids-direct", "bids-agent",
                                        "--out", str(run), "--analysis-dir", str(bids)], cwd=ROOT, stdout=log,
                                       stderr=subprocess.STDOUT)
                log.write(f"exit={code}\n")
            print(f"   compare exit={code}", flush=True)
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
