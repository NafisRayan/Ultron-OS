"""Who may talk to the server.

A website you visit can send requests to 127.0.0.1 from your browser. Binding
to 127.0.0.1 does not stop that, so every request is checked here:
- the Host must be this PC, or the request carries a paired phone's key
  (this also stops DNS rebinding);
- an Origin must belong to the app itself.
"""

from __future__ import annotations

import re
from collections.abc import Awaitable, Callable
from typing import Any
from urllib.parse import urlsplit

from jarvis import bridge

LOCAL = ("127.0.0.1", "localhost", "::1")
APP_ORIGINS = ("http://tauri.localhost", "https://tauri.localhost", "tauri://localhost")
#: Google and MCP servers send the browser back here after a sign-in.
CALLBACK = re.compile(r"/(oauth|callback)(/|$)")
SAFE = ("GET", "HEAD", "OPTIONS")


def _host(value: str) -> str:
    try:
        return (urlsplit(f"//{value}").hostname or "").lower()
    except ValueError:
        return ""


def origin_ok(origin: str, host: str) -> bool:
    if origin in APP_ORIGINS:
        return True
    try:
        parts = urlsplit(origin)
        port = parts.port
    except ValueError:
        return False
    if parts.scheme not in ("http", "https") or not parts.hostname:
        return False
    if parts.netloc.lower() == host.lower():
        return True
    return parts.hostname in LOCAL and 5173 <= (port or 0) <= 5182  # the dev server


def refusal(kind: str, method: str, path: str, headers: dict[str, str]) -> str | None:
    # A paired phone's app has its own origin and proves itself with its key.
    if bridge.get().phone_ok(headers):
        return None
    api = path.startswith(("/api", "/v1"))
    host = headers.get("host", "")
    if _host(host) not in LOCAL:
        # The page itself may load, so a phone can show the pairing screen.
        # Ultron's phone guard decides which files that covers.
        if kind != "http" or method not in SAFE or api:
            return "This address is not allowed."
    origin = headers.get("origin")
    if origin is not None:
        return None if origin_ok(origin, host) else "This website is not allowed."
    outside = headers.get("sec-fetch-site") in ("cross-site", "same-site")
    if not outside:
        return None
    if kind == "websocket" or method not in SAFE:
        return "This website is not allowed."
    if api and not CALLBACK.search(path):
        return "This website is not allowed."
    return None


class Guard:
    """ASGI middleware, so WebSockets are covered too."""

    def __init__(self, app: Any) -> None:
        self.app = app

    async def __call__(
        self,
        scope: dict[str, Any],
        receive: Callable[[], Awaitable[Any]],
        send: Callable[[Any], Awaitable[None]],
    ) -> None:
        if scope["type"] not in ("http", "websocket"):
            await self.app(scope, receive, send)
            return
        headers = {
            k.decode("latin-1").lower(): v.decode("latin-1")
            for k, v in scope["headers"]
        }
        why = refusal(scope["type"], scope.get("method", "GET"), scope["path"], headers)
        if why is None:
            await self.app(scope, receive, send)
        elif scope["type"] == "websocket":
            await receive()
            await send({"type": "websocket.close", "code": 1008, "reason": why})
        else:
            from starlette.responses import JSONResponse

            await JSONResponse({"error": why}, 403)(scope, receive, send)
