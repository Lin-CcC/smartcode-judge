#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Local OpenAI-compatible mock endpoint for LLM chain tests (never leaves 127.0.0.1).

Control plane:
  POST /control {"mode": "ok|401|403|500|slow|nousage|badjson", "reset": true}
  GET  /requests  -> in-memory request log (path/auth/body); never written to disk
Probe endpoint:  POST /v1/chat/completions
"""
import json
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HOST = "127.0.0.1"
PORT = 18123
MODES = {"ok", "401", "403", "500", "slow", "nousage", "badjson"}
STATE = {"mode": "ok", "requests": []}
LOCK = threading.Lock()

SUGGESTION = {
    "dimensions": [
        {"name": "思路", "max": 10, "score": 4, "evidence": "先排序后二分"},
        {"name": "正确性", "max": 10, "score": 4, "evidence": "边界讨论不足"},
    ],
    "total": 8,
    "confidence": 0.9,
    "comment": "mock 建议：思路清楚，边界需补充",
}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def _send(self, status, payload):
        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        try:
            self.wfile.write(raw)
        except Exception:
            pass

    def do_GET(self):
        if self.path.startswith("/health"):
            return self._send(200, {"ok": True, "mode": STATE["mode"]})
        if self.path.startswith("/requests"):
            with LOCK:
                return self._send(200, {"requests": list(STATE["requests"])})
        return self._send(404, {"error": "not found"})

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        if self.path.startswith("/control"):
            try:
                body = json.loads(raw.decode("utf-8") or "{}")
            except ValueError:
                body = {}
            mode = body.get("mode")
            if mode is not None:
                if mode not in MODES:
                    return self._send(400, {"error": "unknown mode " + str(mode)})
                STATE["mode"] = mode
            if body.get("reset"):
                with LOCK:
                    STATE["requests"].clear()
            return self._send(200, {"mode": STATE["mode"]})
        if self.path.endswith("/chat/completions"):
            auth = self.headers.get("Authorization") or ""
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except ValueError:
                payload = {}
            with LOCK:
                STATE["requests"].append({"path": self.path, "auth": auth, "body": payload})
            mode = STATE["mode"]
            if mode == "401":
                return self._send(401, {"error": {"message": "Incorrect API key provided: " + auth}})
            if mode == "403":
                return self._send(403, {"error": {"message": "forbidden"}})
            if mode == "500":
                return self._send(500, {"error": {"message": "mock upstream exploded"}})
            if mode == "slow":
                time.sleep(25)
                return self._send(200, {"choices": [{"message": {"content": "late"}}]})
            content = json.dumps(SUGGESTION, ensure_ascii=False)
            if mode == "badjson":
                content = "抱歉，我无法按 JSON 输出"
            body = {
                "id": "chatcmpl-mock",
                "object": "chat.completion",
                "model": payload.get("model") or "mock-gpt",
                "choices": [{"index": 0, "message": {"role": "assistant", "content": content},
                             "finish_reason": "stop"}],
            }
            if mode != "nousage":
                body["usage"] = {"prompt_tokens": 1200, "completion_tokens": 300, "total_tokens": 1500}
            return self._send(200, body)
        return self._send(404, {"error": "not found"})


def main():
    server = ThreadingHTTPServer((HOST, PORT), Handler)
    print("mock llm listening on http://%s:%d (mode=%s)" % (HOST, PORT, STATE["mode"]), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    sys.exit(main())
