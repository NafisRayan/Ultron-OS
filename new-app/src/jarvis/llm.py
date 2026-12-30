"""Talking to an OpenAI-compatible chat API, streamed or in one go."""

from __future__ import annotations

import asyncio
import json
import re
import time
from collections.abc import AsyncIterator
from typing import Any

import httpx

from jarvis import db, providers


class LLMError(RuntimeError):
    def __init__(self, message: str, status: int = 0) -> None:
        super().__init__(message)
        self.status = status


# --- what went wrong, in words (same rules as frontend lib/advice.ts) ---------


def classify(exc: Exception) -> str:
    status = getattr(exc, "status", 0)
    msg = str(exc).lower()
    if re.search(
        r"context length|context window|maximum context|too many tokens|context_length_exceeded|prompt is too long",
        msg,
    ):
        return "context_overflow"
    if status in (401, 403) or re.search(
        r"unauthori[sz]ed|invalid api key|incorrect api key|api key not valid", msg
    ):
        return "auth"
    if status == 429 or re.search(r"rate limit|too many requests|quota", msg):
        return "rate_limit"
    if status == 404 or re.search(
        r"model.*not found|no such model|does not exist", msg
    ):
        return "model_not_found"
    if isinstance(exc, httpx.TransportError) or "unreachable" in msg:
        return "unreachable"
    return "unknown"


def advice(
    kind: str, provider: dict[str, Any], others: list[dict[str, Any]]
) -> dict[str, Any]:
    name = provider["name"]
    text = {
        "unreachable": (
            f"{name} is unreachable",
            "Check the base URL and your connection.",
        ),
        "auth": (
            f"{name} rejected the API key",
            "Update the key in Settings → Providers.",
        ),
        "rate_limit": (
            f"{name} is rate limiting",
            "Wait a moment, or use another profile.",
        ),
        "context_overflow": (
            "This chat is too long for the model",
            "Start a new chat, or switch to a larger-context profile.",
        ),
        "model_not_found": (
            f'Model "{provider["model"]}" not found',
            "Pick another model in Settings → Providers.",
        ),
    }.get(kind, ("The provider returned an error", "Try again, or switch profile."))
    out: dict[str, Any] = {"kind": kind, "title": text[0], "body": text[1]}
    if others and kind not in ("auth", "model_not_found"):
        out["action"] = {
            "label": f"Switch to {others[0]['name']}",
            "switchToProviderId": others[0]["id"],
        }
    return out


# --- requests -----------------------------------------------------------------


def _headers(p: dict[str, Any]) -> dict[str, str]:
    return {"Authorization": f"Bearer {p['apiKey']}"} if p["apiKey"] else {}


def _payload(
    p: dict[str, Any], messages: list[dict[str, Any]], max_tokens: int | None = None
) -> dict[str, Any]:
    params = p.get("params") or {}
    body: dict[str, Any] = {"model": p["model"], "messages": messages}
    for ours, theirs in (
        ("temperature", "temperature"),
        ("topP", "top_p"),
        ("seed", "seed"),
        ("presencePenalty", "presence_penalty"),
        ("frequencyPenalty", "frequency_penalty"),
    ):
        if isinstance(params.get(ours), int | float):
            body[theirs] = params[ours]
    limit = max_tokens or params.get("maxOutputTokens")
    if isinstance(limit, int):
        # OpenAI's newer models refuse the old name; other services only know it.
        new = "api.openai.com" in p["baseUrl"]
        body["max_completion_tokens" if new else "max_tokens"] = limit
    return body


def _message(status: int, raw: str) -> str:
    """The provider's own explanation, out of its JSON error."""
    detail: Any = raw
    try:
        found = json.loads(raw)
        if isinstance(found, list) and found:  # Gemini wraps it in a list
            found = found[0]
        err = found.get("error", found)
        if isinstance(err, dict):
            meta = err.get("metadata")
            detail = (meta or {}).get("raw") or err.get("message") or raw
        else:
            detail = err
    except (ValueError, AttributeError):
        pass
    return f"The provider answered {status}: {str(detail)[:300]}"


def _need(p: dict[str, Any]) -> None:
    if not providers.configured(p):
        raise LLMError(providers.NOT_CONFIGURED)


def generate(
    system: str,
    prompt: str,
    max_tokens: int = 2000,
    route: str = "helper",
    provider: dict[str, Any] | None = None,
) -> str:
    """One answer, no tools. Hidden `<think>` text is removed."""
    p = provider or providers.active()
    _need(p)
    messages = [
        {"role": "system", "content": system},
        {"role": "user", "content": prompt},
    ]
    started = time.monotonic()
    r = httpx.post(
        f"{p['baseUrl']}/chat/completions",
        headers=_headers(p),
        json=_payload(p, messages, max_tokens),
        timeout=httpx.Timeout(120, connect=15),
    )
    if r.status_code != 200:
        raise LLMError(_message(r.status_code, r.text), r.status_code)
    data = r.json()
    log_usage(route, p["model"], data.get("usage"), time.monotonic() - started)
    text = (data.get("choices") or [{}])[0].get("message", {}).get("content") or ""
    return re.sub(r"<think>.*?(</think>|$)", "", text, flags=re.S).strip()


class ThinkSplitter:
    """Sends `<think>` text in a stream to "reasoning" and the rest to "text"."""

    def __init__(self) -> None:
        self.inside = False
        self.buffer = ""

    def feed(self, piece: str, last: bool = False) -> list[tuple[str, str]]:
        self.buffer += piece
        out = []
        while self.buffer:
            tag = "</think>" if self.inside else "<think>"
            kind = "reasoning" if self.inside else "text"
            at = self.buffer.find(tag)
            if at >= 0:
                if at:
                    out.append((kind, self.buffer[:at]))
                self.buffer = self.buffer[at + len(tag) :]
                self.inside = not self.inside
                continue
            # Hold back an ending that may be the start of a tag.
            keep = 0
            if not last:
                for n in range(min(len(tag) - 1, len(self.buffer)), 0, -1):
                    if tag.startswith(self.buffer[-n:]):
                        keep = n
                        break
            ready = self.buffer[: len(self.buffer) - keep]
            self.buffer = self.buffer[len(self.buffer) - keep :]
            if ready:
                out.append((kind, ready))
            break
        return out


async def stream(
    p: dict[str, Any],
    messages: list[dict[str, Any]],
    tools: list[dict[str, Any]] | None = None,
    tool_choice: Any = None,
) -> AsyncIterator[tuple[str, Any]]:
    """Yields ("text"|"reasoning", str), then ("tools", calls) and ("usage", dict)."""
    _need(p)
    body = _payload(p, messages) | {
        "stream": True,
        "stream_options": {"include_usage": True},
    }
    if tools:
        body["tools"] = tools
        if tool_choice:
            body["tool_choice"] = tool_choice
    timeout = httpx.Timeout(300, connect=15)
    async with httpx.AsyncClient(timeout=timeout) as http:
        for attempt in range(3):
            async with http.stream(
                "POST",
                f"{p['baseUrl']}/chat/completions",
                headers=_headers(p),
                json=body,
            ) as r:
                if r.status_code == 200:
                    async for item in _read(r):
                        yield item
                    return
                raw = (await r.aread()).decode("utf-8", "replace")
                if r.status_code == 400 and "stream_options" in raw:
                    body.pop("stream_options", None)
                    continue
                if r.status_code < 500 or attempt == 2:
                    raise LLMError(_message(r.status_code, raw), r.status_code)
            await asyncio.sleep(1 + attempt)


async def _read(r: httpx.Response) -> AsyncIterator[tuple[str, Any]]:
    calls: dict[int, dict[str, Any]] = {}
    think = ThinkSplitter()
    usage: dict[str, Any] = {}
    async for line in r.aiter_lines():
        if not line.startswith("data:"):
            continue
        data = line[5:].strip()
        if data == "[DONE]":
            break
        try:
            chunk = json.loads(data)
        except ValueError:
            continue
        if chunk.get("error"):
            raise LLMError(_message(0, json.dumps(chunk)))
        usage = chunk.get("usage") or usage
        for choice in (chunk.get("choices") or [])[:1]:
            delta = choice.get("delta") or {}
            if thought := delta.get("reasoning_content") or delta.get("reasoning"):
                yield "reasoning", str(thought)
            if text := delta.get("content"):
                for item in think.feed(text):
                    yield item
            for n, part in enumerate(delta.get("tool_calls") or []):
                # Some services leave out the index; an id then marks a new call.
                index = part.get("index")
                if index is None:
                    index = len(calls) if part.get("id") else max(len(calls) - 1, n)
                call = calls.setdefault(index, {"id": "", "name": "", "args": ""})
                fn = part.get("function") or {}
                call["id"] = part.get("id") or call["id"]
                call["name"] += fn.get("name") or ""
                call["args"] += fn.get("arguments") or ""
                if part.get("extra_content"):  # Gemini wants its signature back
                    call["extra"] = part["extra_content"]
    for item in think.feed("", last=True):
        yield item
    if calls:
        yield "tools", [calls[i] for i in sorted(calls)]
    yield "usage", usage


def embed(texts: list[str]) -> list[list[float]] | None:
    """Vectors, or None when there is no embeddings model or the call fails:
    search then falls back to words."""
    p = providers.active()
    if not texts or not p["embeddingsModel"] or not p["baseUrl"]:
        return None
    try:
        r = httpx.post(
            f"{p['baseUrl']}/embeddings",
            headers=_headers(p),
            json={"model": p["embeddingsModel"], "input": texts},
            timeout=30,
        )
        found = sorted(r.json()["data"], key=lambda d: d.get("index", 0))
        vectors = [d["embedding"] for d in found]
    except (httpx.HTTPError, ValueError, KeyError, TypeError):
        return None
    return vectors if len(vectors) == len(texts) else None


def cosine(a: list[float], b: list[float]) -> float:
    if len(a) != len(b):
        return 0.0
    dot = sum(x * y for x, y in zip(a, b, strict=True))
    size = (sum(x * x for x in a) * sum(y * y for y in b)) ** 0.5
    return dot / size if size else 0.0


def log_usage(
    route: str, model: str, usage: dict[str, Any] | None, seconds: float
) -> None:
    usage = usage or {}
    db.insert(
        "jv_usage",
        route=route,
        model=model,
        prompt_tokens=int(usage.get("prompt_tokens") or 0),
        completion_tokens=int(usage.get("completion_tokens") or 0),
        duration_ms=int(seconds * 1000),
        created=db.now(),
    )


def list_models(base_url: str, key: str, no_key_needed: bool) -> list[str]:
    if not base_url or (not key and not no_key_needed):
        raise ValueError("Set base URL and API key first")
    if not base_url.startswith(("http://", "https://")):
        raise ValueError("Base URL is not a valid http(s) URL")
    try:
        r = httpx.get(
            f"{base_url.rstrip('/')}/models",
            headers={"Authorization": f"Bearer {key}"} if key else {},
            timeout=15,
        )
    except httpx.HTTPError as exc:
        raise LLMError("Could not reach the provider") from exc
    if r.status_code != 200:
        raise LLMError(f"Provider /models failed ({r.status_code})")
    try:
        # Gemini lists "models/x"; its chat API accepts "x".
        return [str(m["id"]).removeprefix("models/") for m in r.json()["data"]]
    except (ValueError, KeyError, TypeError) as exc:
        raise LLMError("Provider /models returned an unexpected answer") from exc
