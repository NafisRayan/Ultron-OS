"""A fake AI provider on this PC, and an empty data folder for every test."""

from __future__ import annotations

import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest
from fastapi.testclient import TestClient


class FakeProvider:
    """Answers from `replies`, oldest first, and keeps every request."""

    def __init__(self) -> None:
        self.replies: list = []
        self.seen: list = []
        self.routes: dict = {}
        outer = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *_: object) -> None:
                pass

            def _send(
                self, status: int, kind: str, data: bytes, **headers: str
            ) -> None:
                self.send_response(status)
                self.send_header("Content-Type", kind)
                self.send_header("Content-Length", str(len(data)))
                for k, v in headers.items():
                    self.send_header(k.replace("_", "-"), v)
                self.end_headers()
                self.wfile.write(data)

            def _any(self) -> None:
                size = int(self.headers.get("Content-Length") or 0)
                raw = self.rfile.read(size)
                try:
                    body = json.loads(raw)
                except ValueError:
                    body = raw
                headers = {k.lower(): v for k, v in self.headers.items()}
                outer.seen.append((self.command, self.path, body, headers))
                route = outer.routes.get((self.command, self.path.split("?")[0]))
                if route:
                    out = route(body, headers) if callable(route) else route
                    status, value = out if isinstance(out, tuple) else (200, out)
                    if isinstance(value, bytes):
                        return self._send(status, "video/mp4", value)
                    return self._send(
                        status, "application/json", json.dumps(value).encode()
                    )
                if self.path.endswith("/chat/completions"):
                    reply = outer.replies.pop(0) if outer.replies else "ok"
                    if isinstance(reply, tuple):
                        data = json.dumps({"error": {"message": reply[1]}}).encode()
                        return self._send(reply[0], "application/json", data)
                    if body.get("stream"):
                        return self._send(200, "text/event-stream", stream(reply))
                    message = {"content": reply}
                    data = {
                        "choices": [{"message": message}],
                        "usage": {"prompt_tokens": 5},
                    }
                    return self._send(
                        200, "application/json", json.dumps(data).encode()
                    )
                return self._send(404, "application/json", b'{"error":"no route"}')

            do_GET = do_POST = do_DELETE = _any

        self.http = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self.http.server_port}/v1"
        threading.Thread(target=self.http.serve_forever, daemon=True).start()

    def chats(self) -> list:
        return [
            body for _, path, body, _ in self.seen if path.endswith("/chat/completions")
        ]


def stream(reply: object) -> bytes:
    """Text, or a list of deltas."""
    deltas = [{"content": c} for c in reply] if isinstance(reply, str) else reply
    chunks = [{"choices": [{"delta": d}]} for d in deltas]
    chunks.append(
        {"choices": [], "usage": {"prompt_tokens": 100, "completion_tokens": 20}}
    )
    lines = [f"data: {json.dumps(c)}\n\n" for c in chunks]
    return "".join([*lines, "data: [DONE]\n\n"]).encode()


def call(name: str, args: object, call_id: str = "c1", **extra: object) -> list:
    text = args if isinstance(args, str) else json.dumps(args)
    half = len(text) // 2
    return [
        {
            "tool_calls": [
                {
                    "index": 0,
                    "id": call_id,
                    "function": {"name": name, "arguments": text[:half]},
                    **extra,
                }
            ]
        },
        {"tool_calls": [{"index": 0, "function": {"arguments": text[half:]}}]},
    ]


@pytest.fixture(autouse=True)
def home(tmp_path, monkeypatch):
    monkeypatch.setenv("OPENJARVIS_HOME", str(tmp_path))
    from jarvis import agent, bridge, mcp, search

    bridge.use(bridge.Bridge())
    search.clear()
    mcp._tools_cache.clear()
    agent._summaries.clear()
    return tmp_path


@pytest.fixture(scope="session")
def _server():
    fake = FakeProvider()
    yield fake
    fake.http.shutdown()


@pytest.fixture
def fake(_server):
    _server.replies, _server.seen, _server.routes = [], [], {}
    return _server


@pytest.fixture
def api():
    from jarvis.app import create_app

    with TestClient(create_app(clock=False), base_url="http://127.0.0.1") as client:
        yield client


@pytest.fixture
def provider(fake):
    from jarvis import providers

    return providers.create(
        {
            "name": "Fake",
            "kind": "other",
            "baseUrl": fake.url,
            "model": "m1",
            "apiKey": "k",
            "contextWindow": 100_000,
        }
    )


def user(text: str, message_id: str = "u1") -> dict:
    return {"id": message_id, "role": "user", "parts": [{"type": "text", "text": text}]}


def events(response) -> list:
    assert response.status_code == 200, response.text
    lines = [x[6:] for x in response.text.split("\n\n") if x.startswith("data: ")]
    assert lines[-1] == "[DONE]"
    return [json.loads(x) for x in lines[:-1]]
