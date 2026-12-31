"""Remote MCP servers: their tools join the chat as `mcp_<server>_<tool>`.

A small client for the parts chat needs (initialize, tools/list, tools/call)
over Streamable HTTP or the older SSE transport, with OAuth sign-in.
"""

from __future__ import annotations

import base64
import hashlib
import json
import logging
import re
import secrets
import threading
import time
from collections.abc import Iterator
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from typing import Any
from urllib.parse import urlencode, urljoin, urlsplit

import httpx

from jarvis import config, db, web

log = logging.getLogger(__name__)
VERSION = "2025-06-18"
LIST_TIMEOUT = 5.0
_tools_cache: dict[int, tuple[float, list[dict[str, Any]]]] = {}


class NeedsSignIn(RuntimeError):
    pass


def slug(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")[:24] or "server"


def tool_name(server: str, tool: str) -> str:
    return f"mcp_{slug(server)}_{re.sub(r'[^a-zA-Z0-9_-]', '_', tool)}"[:64]


# --- the list of servers ------------------------------------------------------------


def servers() -> list[dict[str, Any]]:
    return db.rows("SELECT * FROM jv_mcp ORDER BY id")


def public(r: dict[str, Any]) -> dict[str, Any]:
    oauth = db.loads(r["oauth"], {})
    return {
        "id": r["id"],
        "name": r["name"],
        "transport": r["transport"],
        "url": r["url"],
        "enabled": bool(r["enabled"]),
        "writeTools": db.loads(r["write_tools"], []),
        "headerNames": list(db.loads(r["headers"], {})),
        "oauthConnected": bool(oauth.get("tokens")),
        "oauthPending": bool(oauth.get("state") and not oauth.get("tokens")),
    }


def check_url(url: str) -> str:
    """A public server, or a program on this PC that you typed in yourself."""
    parts = urlsplit(url)
    if parts.scheme in ("http", "https") and parts.hostname in (
        "127.0.0.1",
        "localhost",
    ):
        return url
    return web.check_public(url)


def save(body: dict[str, Any], server_id: int | None = None) -> dict[str, Any] | None:
    values: dict[str, Any] = {}
    if "name" in body or server_id is None:
        name = str(body.get("name") or "").strip()
        if not 0 < len(name) <= 40:
            raise ValueError("name is required (at most 40 characters)")
        values["name"] = name
    if "url" in body or server_id is None:
        values["url"] = check_url(str(body.get("url") or "").strip())
    if "transport" in body or server_id is None:
        values["transport"] = body.get("transport", "http")
        if values["transport"] not in ("http", "sse"):
            raise ValueError("transport must be http or sse")
    headers = body.get("headers")
    if headers:
        if not isinstance(headers, dict) or not all(
            isinstance(v, str) for v in headers.values()
        ):
            raise ValueError("headers must be text")
        values["headers"] = json.dumps(headers)
    if "enabled" in body:
        values["enabled"] = bool(body["enabled"])
    write = body.get("writeTools")
    if write is not None:
        if not isinstance(write, list) or not all(isinstance(t, str) for t in write):
            raise ValueError("writeTools must be a list of names")
        values["write_tools"] = json.dumps(write)
    if server_id is None:
        server_id = db.insert("jv_mcp", **values)
    else:
        old = db.one("SELECT url FROM jv_mcp WHERE id=?", server_id)
        if old and values.get("url", old["url"]) != old["url"]:
            # Keys and sign-in belong to the old address.
            values["oauth"] = "{}"
            values.setdefault("headers", "{}")
        if not db.update("jv_mcp", server_id, **values):
            return None
    _tools_cache.pop(server_id, None)
    return db.one("SELECT * FROM jv_mcp WHERE id=?", server_id)


# --- the protocol ---------------------------------------------------------------------


def _message(
    kind: str, params: dict[str, Any] | None, msg_id: int | None
) -> dict[str, Any]:
    out: dict[str, Any] = {"jsonrpc": "2.0", "method": kind, "params": params or {}}
    return out if msg_id is None else out | {"id": msg_id}


def _events(lines: Iterator[str]) -> Iterator[tuple[str, str]]:
    event, data = "message", []
    for line in lines:
        if line.startswith("event:"):
            event = line[6:].strip()
        elif line.startswith("data:"):
            data.append(line[5:].removeprefix(" "))
        elif not line and data:
            yield event, "\n".join(data)
            event, data = "message", []


def _result(msg: dict[str, Any]) -> Any:
    if "error" in msg:
        raise RuntimeError(str(msg["error"].get("message", "MCP error"))[:300])
    return msg.get("result")


class _Http:
    """Streamable HTTP: every call is one POST, answered as JSON or a short stream."""

    def __init__(self, http: httpx.Client, url: str) -> None:
        self.http, self.url, self.extra = http, url, {}

    def call(self, kind: str, params: dict[str, Any] | None, msg_id: int | None) -> Any:
        with self.http.stream(
            "POST",
            self.url,
            json=_message(kind, params, msg_id),
            headers={"Accept": "application/json, text/event-stream", **self.extra},
        ) as r:
            if r.status_code == 401:
                raise NeedsSignIn("This server needs you to sign in.")
            r.raise_for_status()
            if session := r.headers.get("mcp-session-id"):
                self.extra = {
                    "Mcp-Session-Id": session,
                    "MCP-Protocol-Version": VERSION,
                }
            if msg_id is None:
                return None
            if "text/event-stream" in r.headers.get("content-type", ""):
                for _, data in _events(r.iter_lines()):
                    msg = json.loads(data)
                    if msg.get("id") == msg_id:
                        return _result(msg)
                raise RuntimeError("the server closed the stream without an answer")
            r.read()
            return _result(r.json())


class _Sse:
    """The older transport: one long GET carries the answers to separate POSTs."""

    def __init__(self, http: httpx.Client, url: str) -> None:
        self.http = http
        self.stream = http.stream("GET", url, headers={"Accept": "text/event-stream"})
        r = self.stream.__enter__()
        if r.status_code == 401:
            raise NeedsSignIn("This server needs you to sign in.")
        r.raise_for_status()
        self.events = _events(r.iter_lines())
        for event, data in self.events:
            if event == "endpoint":
                self.post = urljoin(url, data)
                break
        else:
            raise RuntimeError("the server sent no endpoint")
        if urlsplit(self.post).netloc != urlsplit(url).netloc:
            raise RuntimeError("the server pointed to a different host")

    def call(self, kind: str, params: dict[str, Any] | None, msg_id: int | None) -> Any:
        self.http.post(
            self.post, json=_message(kind, params, msg_id)
        ).raise_for_status()
        if msg_id is None:
            return None
        for _, data in self.events:
            msg = json.loads(data)
            if msg.get("id") == msg_id:
                return _result(msg)
        raise RuntimeError("the server closed the connection")


@contextmanager
def _connect(server: dict[str, Any], timeout: float) -> Iterator[Any]:
    check_url(server["url"])
    headers = dict(db.loads(server["headers"], {}))
    if token := _access_token(server):
        headers["Authorization"] = f"Bearer {token}"
    with httpx.Client(headers=headers, timeout=timeout) as http:
        link: Any = None
        try:
            link = (_Sse if server["transport"] == "sse" else _Http)(
                http, server["url"]
            )
            link.call(
                "initialize",
                {
                    "protocolVersion": VERSION,
                    "capabilities": {},
                    "clientInfo": {"name": config.name(), "version": "1"},
                },
                1,
            )
            link.call("notifications/initialized", None, None)
            yield link
        finally:
            if isinstance(link, _Sse):
                link.stream.__exit__(None, None, None)


def _list(server: dict[str, Any]) -> list[dict[str, Any]]:
    hit = _tools_cache.get(server["id"])
    if hit and time.monotonic() - hit[0] < 300:
        return hit[1]
    with _connect(server, LIST_TIMEOUT) as link:
        tools = (link.call("tools/list", None, 2) or {}).get("tools", [])
    _tools_cache[server["id"]] = (time.monotonic(), tools)
    return tools


def tools() -> list[dict[str, Any]]:
    """Tools of every enabled server. A server that is down is left out."""

    def one(server: dict[str, Any]) -> list[dict[str, Any]]:
        try:
            found = _list(server)
        except Exception as exc:
            log.warning("MCP server %s is not available: %s", server["name"], exc)
            return []
        write = db.loads(server["write_tools"], ["*"])
        return [
            {
                "name": tool_name(server["name"], t["name"]),
                "description": str(t.get("description") or t["name"])[:1000],
                "schema": t.get("inputSchema") or {"type": "object", "properties": {}},
                "ask": "*" in write or t["name"] in write,
                "call": lambda args, s=server, n=t["name"]: call(s, n, args),
            }
            for t in found
        ]

    on = [s for s in servers() if s["enabled"]]
    if not on:
        return []
    with ThreadPoolExecutor(max_workers=8) as pool:
        return [t for found in pool.map(one, on) for t in found]


def call(server: dict[str, Any], name: str, args: dict[str, Any]) -> Any:
    with _connect(server, 60) as link:
        out = link.call("tools/call", {"name": name, "arguments": args}, 2) or {}
    text = "\n".join(
        c["text"] if c.get("type") == "text" else f"[{c.get('type')} content]"
        for c in out.get("content", [])
    )
    if out.get("isError"):
        raise RuntimeError(text[:500] or "the tool failed")
    return out.get("structuredContent") or {"text": text}


# --- OAuth (authorization code with PKCE, client registered on the fly) ----------------

_auth_lock = threading.Lock()


def _keep(server_id: int, oauth: dict[str, Any]) -> None:
    db.update("jv_mcp", server_id, oauth=json.dumps(oauth))


def _get_json(url: str) -> dict[str, Any] | None:
    try:
        check_url(url)
        r = httpx.get(url, timeout=10)
        return r.json() if r.status_code == 200 else None
    except (httpx.HTTPError, ValueError):
        return None


def _discover(url: str) -> dict[str, Any]:
    parts = urlsplit(url)
    origin, path = f"{parts.scheme}://{parts.netloc}", parts.path.rstrip("/")
    known = "/.well-known/oauth-protected-resource"
    resource = _get_json(f"{origin}{known}{path}") or _get_json(origin + known) or {}
    issuer = (resource.get("authorization_servers") or [origin])[0].rstrip("/")
    at = urlsplit(issuer)
    base = f"{at.scheme}://{at.netloc}"
    for candidate in (
        f"{base}/.well-known/oauth-authorization-server{at.path}",
        f"{base}/.well-known/openid-configuration{at.path}",
        f"{issuer}/.well-known/openid-configuration",
    ):
        found = _get_json(candidate)
        if (
            found
            and found.get("authorization_endpoint")
            and found.get("token_endpoint")
        ):
            return found
    raise RuntimeError("This server does not offer a sign-in the app understands.")


def start_sign_in(server_id: int, callback: str) -> str:
    server = db.one("SELECT * FROM jv_mcp WHERE id=?", server_id)
    if not server:
        raise LookupError("not found")
    check_url(server["url"])
    meta = _discover(server["url"])
    for key in ("authorization_endpoint", "token_endpoint", "registration_endpoint"):
        if meta.get(key):
            check_url(meta[key])
    if not meta.get("registration_endpoint"):
        raise RuntimeError(
            "This server does not let apps register. Use a header with a token."
        )
    r = httpx.post(
        meta["registration_endpoint"],
        json={
            "client_name": config.name(),
            "redirect_uris": [callback],
            "grant_types": ["authorization_code", "refresh_token"],
            "response_types": ["code"],
            "token_endpoint_auth_method": "none",
        },
        timeout=15,
    )
    r.raise_for_status()
    verifier, state = secrets.token_urlsafe(48), secrets.token_urlsafe(24)
    digest = hashlib.sha256(verifier.encode()).digest()
    client = r.json()["client_id"]
    _keep(
        server_id,
        {
            "state": state,
            "verifier": verifier,
            "client": client,
            "callback": callback,
            "token_endpoint": meta["token_endpoint"],
        },
    )
    query = {
        "response_type": "code",
        "client_id": client,
        "redirect_uri": callback,
        "state": state,
        "code_challenge": base64.urlsafe_b64encode(digest).decode().rstrip("="),
        "code_challenge_method": "S256",
        "resource": server["url"],
    }
    if scopes := meta.get("scopes_supported"):
        query["scope"] = " ".join(scopes)
    mark = "&" if "?" in meta["authorization_endpoint"] else "?"
    return meta["authorization_endpoint"] + mark + urlencode(query)


def _token(oauth: dict[str, Any], **form: str) -> dict[str, Any]:
    r = httpx.post(
        check_url(oauth["token_endpoint"]),
        data={"client_id": oauth["client"], **form},
        headers={"Accept": "application/json"},
        timeout=15,
    )
    r.raise_for_status()
    got = r.json()
    old = oauth.get("tokens") or {}
    return {
        "access": got["access_token"],
        "refresh": got.get("refresh_token") or old.get("refresh"),
        "expires": time.time() + float(got.get("expires_in") or 3600),
    }


def finish_sign_in(code: str, state: str) -> bool:
    for server in servers():
        oauth = db.loads(server["oauth"], {})
        if state and secrets.compare_digest(str(oauth.get("state") or ""), state):
            tokens = _token(
                oauth,
                grant_type="authorization_code",
                code=code,
                redirect_uri=oauth["callback"],
                code_verifier=oauth["verifier"],
            )
            kept = {k: oauth[k] for k in ("client", "token_endpoint")}
            _keep(server["id"], kept | {"tokens": tokens})
            _tools_cache.pop(server["id"], None)
            return True
    return False


def _access_token(server: dict[str, Any]) -> str | None:
    with _auth_lock:
        row = db.one("SELECT oauth FROM jv_mcp WHERE id=?", server["id"])
        oauth = db.loads(row["oauth"], {}) if row else {}
        tokens = oauth.get("tokens")
        if not tokens:
            return None
        if tokens["expires"] < time.time() + 60 and tokens.get("refresh"):
            tokens = _token(
                oauth, grant_type="refresh_token", refresh_token=tokens["refresh"]
            )
            _keep(server["id"], oauth | {"tokens": tokens})
        return tokens["access"]
