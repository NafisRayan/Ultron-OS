import pytest

from jarvis import bridge
from jarvis.guard import refusal

HOST = {"host": "127.0.0.1:8000"}


@pytest.mark.parametrize(
    ("method", "path", "headers", "allowed"),
    [
        ("GET", "/api/settings", HOST, True),
        ("POST", "/api/chat", {**HOST, "origin": "http://127.0.0.1:8000"}, True),
        (
            "POST",
            "/api/chat",
            {"host": "localhost:8000", "origin": "http://localhost:5173"},
            True,
        ),
        ("POST", "/api/chat", {**HOST, "origin": "http://tauri.localhost"}, True),
        ("POST", "/api/chat", {"host": "[::1]:8000"}, True),
        ("POST", "/api/chat", {**HOST, "origin": "https://evil.example"}, False),
        ("POST", "/api/chat", {**HOST, "origin": "null"}, False),
        ("POST", "/api/chat", {**HOST, "origin": "http://localhost:3000"}, False),
        (
            "POST",
            "/v1/ultron/ask",
            {**HOST, "origin": "http://127.0.0.1.evil.example"},
            False,
        ),
        ("POST", "/api/inbox", {**HOST, "sec-fetch-site": "cross-site"}, False),
        ("GET", "/api/backup", {**HOST, "sec-fetch-site": "cross-site"}, False),
        ("GET", "/api/backup", {**HOST, "sec-fetch-site": "same-site"}, False),
        ("GET", "/", {**HOST, "sec-fetch-site": "cross-site"}, True),
        (
            "GET",
            "/api/mcp/oauth/callback",
            {**HOST, "sec-fetch-site": "cross-site"},
            True,
        ),
        ("GET", "/api/settings", {"host": "evil.example"}, False),
        ("GET", "/api/settings", {"host": "127.0.0.1.evil.example"}, False),
        ("GET", "/api/settings", {}, False),
        ("GET", "/", {"host": "pc.tail1.ts.net"}, True),
        ("POST", "/", {"host": "pc.tail1.ts.net"}, False),
    ],
)
def test_who_may_call(method, path, headers, allowed):
    assert (refusal("http", method, path, headers) is None) is allowed


def test_websocket_origin_is_checked():
    assert refusal(
        "websocket", "GET", "/v1/x", {**HOST, "origin": "https://evil.example"}
    )
    assert (
        refusal(
            "websocket", "GET", "/v1/x", {**HOST, "origin": "http://127.0.0.1:8000"}
        )
        is None
    )


def test_a_paired_phone_may_call():
    class Paired(bridge.Bridge):
        def phone_ok(self, headers):
            return headers.get("x-ultron-phone") == "key"

    bridge.use(Paired())
    there = {"host": "pc.tail1.ts.net", "origin": "http://tauri.localhost"}
    assert (
        refusal("http", "POST", "/api/chat", {**there, "x-ultron-phone": "key"}) is None
    )
    assert refusal("http", "POST", "/api/chat", {**there, "x-ultron-phone": "no"})


def test_the_server_uses_it(api):
    r = api.post(
        "/api/data/todos",
        json={"text": "x"},
        headers={"origin": "https://evil.example"},
    )
    assert r.status_code == 403
    assert api.get("/api/data/todos").json() == {"todos": []}
    assert api.get("/api/settings", headers={"host": "evil.example"}).status_code == 403
