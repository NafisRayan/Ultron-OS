"""The saved chat. Messages are kept as the interface sends them (AI SDK shape)."""

from __future__ import annotations

import json
import threading
from typing import Any

from jarvis import config, db

Message = dict[str, Any]
LIMIT = 50
#: The interface puts this in place of old photos to keep a request small.
OMITTED = "[An earlier photo was left out of this request to keep it small]"
_lock = threading.Lock()
_epoch = 0


def epoch() -> int:
    """Goes up when the chat is cleared, so a reply that was still being written
    does not bring the old chat back."""
    return _epoch


def text_of(message: Message) -> str:
    parts = message.get("parts") or []
    return "\n".join(
        p["text"]
        for p in parts
        if p.get("type") == "text" and isinstance(p.get("text"), str)
    )


def _without_notes(message: Message) -> Message | None:
    parts = [p for p in message["parts"] if p.get("text") != OMITTED]
    if len(parts) == len(message["parts"]):
        return message
    return {**message, "parts": parts} if parts else None


def save(messages: list[Message], known: list[str] | None = None) -> None:
    """Adds new messages, updates changed ones and removes those the interface
    dropped. With `known` only messages it said it had can be removed: the
    others belong to conversations it did not load."""
    incoming = [
        m
        for m in messages
        if m.get("role") in ("user", "assistant")
        and not str(m["id"]).startswith("legacy-")
    ][-LIMIT:]
    ids = [m["id"] for m in incoming]
    with _lock, db.tx() as con:
        stored = {
            r["client_id"]: r["message"]
            for r in con.execute(
                "SELECT client_id, message FROM jv_messages WHERE client_id IS NOT NULL"
            )
        }
        for old in stored:
            if old not in ids and (known is None or old in known):
                con.execute("DELETE FROM jv_messages WHERE client_id=?", (old,))
        for full in incoming:
            m = _without_notes(full)
            if m is None:
                continue
            blob = json.dumps(m, ensure_ascii=False)
            if m["id"] not in stored:
                con.execute(
                    "INSERT INTO jv_messages (client_id, role, content, message, created) VALUES (?,?,?,?,?)",
                    (m["id"], m["role"], text_of(m)[:20_000], blob, db.now()),
                )
            elif m is full and blob != stored[m["id"]]:
                # e.g. an answered approval; never replaced by a trimmed copy
                con.execute(
                    "UPDATE jv_messages SET content=?, message=? WHERE client_id=?",
                    (text_of(m)[:20_000], blob, m["id"]),
                )


def load() -> list[Message]:
    found = db.rows("SELECT * FROM jv_messages ORDER BY id DESC LIMIT 1000")
    out: list[Message] = []
    from_chat = 0
    for r in found:
        message = db.loads(r["message"], {})
        if message:
            from_chat += 1
            if from_chat <= LIMIT:
                out.append(message)
        else:
            out.append(
                {
                    "id": f"legacy-{r['id']}",
                    "role": r["role"],
                    "parts": [{"type": "text", "text": r["content"]}],
                    "metadata": {"createdAt": int(r["created"] * 1000)},
                }
            )
    return out[::-1]


def post(text: str) -> None:
    """A message from the server itself: a report or a reminder."""
    db.insert("jv_messages", role="assistant", content=text, created=db.now())


def clear() -> None:
    global _epoch
    with _lock:
        _epoch += 1
        db.run("DELETE FROM jv_messages WHERE client_id IS NOT NULL")


def delete(ids: list[str]) -> int:
    gone = 0
    for i in ids:
        if i.startswith("legacy-") and i[7:].isdigit():
            gone += db.run(
                "DELETE FROM jv_messages WHERE id=? AND client_id IS NULL", int(i[7:])
            )
        else:
            gone += db.run("DELETE FROM jv_messages WHERE client_id=?", i)
    return gone


def search(query: str, limit: int = 20) -> list[dict[str, Any]]:
    query = query.strip()
    if not query:
        return []
    sql = r"SELECT * FROM jv_messages WHERE content LIKE ? ESCAPE '\' ORDER BY id DESC LIMIT ?"
    return [
        {
            "id": r["id"],
            "role": r["role"],
            "content": r["content"][:300],
            "createdAt": db.iso(r["created"]),
        }
        for r in db.rows(sql, db.like(query), limit)
    ]


def export(kind: str) -> str:
    found = db.rows("SELECT role, content, created FROM jv_messages ORDER BY id")
    items = [
        {"role": r["role"], "content": r["content"], "createdAt": db.iso(r["created"])}
        for r in found
    ]
    if kind == "json":
        return json.dumps(items, indent=2, ensure_ascii=False)
    head = f"# {config.name()} conversation export\n\n_Exported {db.iso(db.now())}_\n"
    return head + "".join(
        f"\n---\n\n## {i['role']} — {i['createdAt']}\n\n{i['content']}\n" for i in items
    )
