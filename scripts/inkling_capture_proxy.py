"""Capture exact OpenAI-compatible chat request and response bodies for one benchmark.

Listens on loopback only. Authorization headers are forwarded, never written to disk.
"""

import argparse
import json
import re
import threading
import time
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import requests


def utc_now():
    return datetime.now(timezone.utc).isoformat()


class CaptureServer(ThreadingHTTPServer):
    def __init__(self, address, output_dir, upstream):
        super().__init__(address, CaptureHandler)
        self.output_dir = output_dir
        self.upstream = upstream.rstrip("/")
        self.label = "unlabelled"
        self.number = 0
        self.lock = threading.Lock()

    def next_name(self):
        with self.lock:
            self.number += 1
            return f"{self.number:04d}-{self.label}"


class CaptureHandler(BaseHTTPRequestHandler):
    server: CaptureServer

    def log_message(self, format_string, *args):
        print(format_string % args, flush=True)

    def send_json(self, code, body):
        raw = json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self):
        if self.path == "/health":
            self.send_json(200, {"status": "UP", "label": self.server.label, "calls": self.server.number})
        else:
            self.send_json(404, {"error": "not found"})

    def do_POST(self):
        size = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(size)
        if self.path == "/control/label":
            label = json.loads(body)["label"]
            if not isinstance(label, str) or not re.fullmatch(r"[a-z0-9_-]{1,64}", label):
                self.send_json(400, {"error": "invalid label"})
                return
            with self.server.lock:
                self.server.label = label
            self.send_json(200, {"label": label})
            return
        if self.path != "/v1/chat/completions":
            self.send_json(404, {"error": "not found"})
            return

        name = self.server.next_name()
        output = self.server.output_dir
        (output / f"{name}.request.json").write_bytes(body)
        start_wall = utc_now()
        start = time.perf_counter()
        meta = {"label": self.server.label, "startedAtUtc": start_wall,
                "requestBytes": len(body), "path": self.path}
        try:
            upstream = requests.post(
                self.server.upstream + self.path,
                data=body,
                headers={
                    "Content-Type": self.headers.get("Content-Type", "application/json"),
                    "Authorization": self.headers.get("Authorization", ""),
                },
                timeout=3600,  # v10 직접 호출(재시도 없음, 3,600초)이 프록시에서 끊기지 않게
            )
            response_body = upstream.content
            status = upstream.status_code
            content_type = upstream.headers.get("Content-Type", "application/json")
        except requests.RequestException as error:
            status = 502
            response_body = json.dumps({"error": type(error).__name__, "detail": str(error)}).encode("utf-8")
            content_type = "application/json"
        meta.update({"finishedAtUtc": utc_now(), "durationMs": round((time.perf_counter() - start) * 1000),
                     "statusCode": status, "responseBytes": len(response_body)})
        (output / f"{name}.response.json").write_bytes(response_body)
        (output / f"{name}.meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(response_body)))
        self.end_headers()
        try:
            self.wfile.write(response_body)
        except (BrokenPipeError, ConnectionResetError):
            pass
        print(f"captured {name}: {status}, {meta['durationMs']} ms", flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--upstream", default="http://192.168.200.230:8002")
    parser.add_argument("--port", type=int, default=8999)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    server = CaptureServer(("127.0.0.1", args.port), args.out, args.upstream)
    print(f"capture proxy listening on 127.0.0.1:{args.port}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
