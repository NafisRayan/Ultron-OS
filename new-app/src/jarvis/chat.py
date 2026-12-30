"""The chat request: who is talking, which provider, and the event stream."""

from __future__ import annotations

import json
import logging
import time
from collections.abc import AsyncIterator
from typing import Any

from jarvis import agent, history, llm, providers, settings, store, tools

log = logging.getLogger(__name__)
Row = dict[str, Any]
HEADERS = {
    "x-vercel-ai-ui-message-stream": "v1",
    "Cache-Control": "no-cache",
    "X-Accel-Buffering": "no",
}
LANGUAGES = {
    "bn": "Bangla",
    "hi": "Hindi",
    "es": "Spanish",
    "fr": "French",
    "de": "German",
    "ar": "Arabic",
}


class Refused(Exception):
    """The provider failed before its first word; `body` goes to the interface."""

    def __init__(self, status: int, body: Row) -> None:
        super().__init__(body["error"])
        self.status, self.body = status, body


def check_messages(value: Any) -> list[Row]:
    good = isinstance(value, list) and all(
        isinstance(m, dict)
        and m.get("role") in ("user", "assistant")
        and isinstance(m.get("id"), str)
        and isinstance(m.get("parts"), list)
        and all(
            isinstance(p, dict) and isinstance(p.get("type"), str) for p in m["parts"]
        )
        for m in value
    )
    if not good:
        raise ValueError("messages (a list of {id, role, parts}) is required")
    return value


def check_known(value: Any) -> list[str] | None:
    if value is None:
        return None
    if not isinstance(value, list) or not all(isinstance(i, str) for i in value):
        raise ValueError("knownIds must be a list of ids")
    return value


def context(body: Row) -> tuple[tools.Context, str, Row]:
    """The project and persona of this message. A persona you picked beats the
    project's own."""
    project = (
        store.thing("project", body.get("projectId")) if body.get("projectId") else None
    )
    persona_id = body.get("personaId") or (project or {}).get("personaId")
    persona = store.thing("persona", persona_id) if persona_id else None
    lines = []
    if persona and persona["systemPrompt"]:
        lines.append(
            f'You are acting as the persona "{persona["name"]}".\n{persona["systemPrompt"]}'
        )
    if project and project["systemPrompt"]:
        lines.append(
            f'Project "{project["name"]}" instructions:\n{project["systemPrompt"]}'
        )
    language = LANGUAGES.get(settings.get()["uiLanguage"])
    if language:
        lines.append(f"Reply in {language} unless the user writes in another language.")
    pinned = (persona or {}).get("providerId") or (project or {}).get("providerId")
    p = providers.find(pinned) if pinned else None
    if not p or not providers.configured(p):
        p = providers.active()
    device = body.get("clientDevice")
    ctx = tools.Context(
        project_id=project["id"] if project else None,
        memory_persona=persona["id"]
        if persona and persona["memoryScope"] == "own"
        else None,
        provider=p,
        device=device if isinstance(device, dict) else None,
    )
    meta = {
        "projectId": ctx.project_id,
        "personaId": persona["id"] if persona else None,
        "personaName": persona["name"] if persona else None,
        "createdAt": int(time.time() * 1000),
    }
    return ctx, "\n\n".join(lines), meta


def _refused(exc: Exception, p: Row) -> Refused:
    kind = llm.classify(exc)
    if kind == "unknown":
        return Refused(400, {"error": str(exc)[:500] or "Model unavailable."})
    others = [o for o in providers.listing() if o["id"] != p["id"]]
    tip = llm.advice(kind, p, others)
    return Refused(
        502 if kind == "unreachable" else 400, {"error": tip["title"], "advice": tip}
    )


async def reply(body: Row) -> AsyncIterator[str]:
    """Starts the reply. Raises `Refused` when the provider fails at once, so
    the interface gets a clear error in place of a broken stream."""
    messages = check_messages(body.get("messages"))
    if not messages:
        raise ValueError("messages must not be empty")
    known = check_known(body.get("knownIds"))
    ctx, extra, meta = context(body)
    if not providers.configured(ctx.provider):
        raise Refused(400, {"error": providers.NOT_CONFIGURED})
    epoch = history.epoch()
    history.save(messages, known)
    going_on = messages[-1]["role"] == "assistant"
    state = agent.Reply(messages[-1] if going_on else None)
    mode = "research" if body.get("mode") == "research" else "chat"
    chunks = agent.answer(messages, ctx, mode, extra, meta, state)
    held = []
    try:
        async for chunk in chunks:
            held.append(chunk)
            if chunk["type"] != "start":
                break
    except Exception as exc:
        log.info("chat failed before the first word: %s", exc)
        raise _refused(exc, ctx.provider) from exc

    async def events() -> AsyncIterator[str]:
        try:
            for chunk in held:
                yield _event(chunk)
            async for chunk in chunks:
                yield _event(chunk)
        except Exception as exc:
            log.warning("chat stopped: %s: %s", type(exc).__name__, exc)
            yield _event(
                {
                    "type": "error",
                    "errorText": _refused(exc, ctx.provider).body["error"],
                }
            )
        finally:
            # Also when you press Stop: what was written so far is kept.
            _finish(messages, state, known, epoch, going_on)
        yield "data: [DONE]\n\n"

    return events()


def _event(chunk: Row) -> str:
    return f"data: {json.dumps(chunk, ensure_ascii=False, default=str)}\n\n"


def _finish(
    messages: list[Row],
    state: agent.Reply,
    known: list[str] | None,
    epoch: int,
    going_on: bool,
) -> None:
    if history.epoch() != epoch:
        return  # you pressed "New chat" while it was writing
    for part in state.parts:
        if part.get("state") == "streaming":
            part["state"] = "done"
    if not any(p["type"] != "step-start" for p in state.parts):
        return
    before = messages[:-1] if going_on else messages
    try:
        history.save(
            [*before, json.loads(json.dumps(state.message(), default=str))], known
        )
    except Exception:
        log.exception("could not save the chat")
