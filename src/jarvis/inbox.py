"""Text, links and files sent between your PC and phone. Kept for 24 hours."""

from __future__ import annotations

from typing import Any

from jarvis import db

MAX_FILE = 10_000_000
KEEP_S = 86400


def purge() -> int:
    return db.run("DELETE FROM jv_inbox WHERE created<?", db.now() - KEEP_S)


def add(
    content: str = "", name: str = "", mime: str = "", data: bytes | None = None
) -> dict[str, Any]:
    purge()
    if data is not None:
        kind = "image" if mime.startswith("image/") else "file"
    else:
        one_link = (
            content.startswith(("http://", "https://")) and not content.split()[1:]
        )
        kind = "url" if one_link else "text"
    new = db.insert(
        "jv_inbox",
        kind=kind,
        content=content,
        name=name,
        mime=mime,
        data=data,
        created=db.now(),
    )
    return _show(db.one("SELECT * FROM jv_inbox WHERE id=?", new) or {})


def _show(r: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": r["id"],
        "kind": r["kind"],
        "content": r["content"],
        "name": r["name"],
        "createdAt": db.iso(r["created"]),
        "consumedAt": db.iso(r["consumed"]),
    }


def listing(limit: int = 30) -> list[dict[str, Any]]:
    purge()
    return [
        _show(r)
        for r in db.rows("SELECT * FROM jv_inbox ORDER BY id DESC LIMIT ?", limit)
    ]


def read(limit: int = 10) -> list[dict[str, Any]]:
    """For the assistant: marks what it read, and opens text files."""
    from jarvis import documents

    out = []
    for item in listing(limit):
        r = db.one("SELECT mime, data FROM jv_inbox WHERE id=?", item["id"]) or {}
        if item["kind"] == "file" and r.get("data"):
            try:
                item["text"] = documents.extract(item["name"], r["mime"], r["data"])[
                    :8000
                ]
            except ValueError as exc:
                item["text"] = f"({exc})"
        db.update("jv_inbox", item["id"], consumed=db.now())
        out.append(item)
    return out
