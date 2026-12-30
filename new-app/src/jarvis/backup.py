"""Backup file: export, and import of this app's or JARVIS's exported file.

Importing adds to what is here and skips what is already there. It never
deletes, so a wrong file cannot cost you anything. Keys and sign-ins are never
in the file.
"""

from __future__ import annotations

import base64
import binascii
from collections.abc import Callable
from typing import Any

from jarvis import db, media, providers, settings, store

Row = dict[str, Any]
SETTINGS = (
    "ttsVoice",
    "location",
    "rssFeeds",
    "imageMode",
    "imageModel",
    "videoModel",
    "embeddingsModel",
    "baseUrl",
    "model",
)


def export() -> Row:
    active = providers.active()["id"]
    personas = store.things("persona")
    names = {p["id"]: p["name"] for p in personas}
    images = db.rows("SELECT * FROM jv_images ORDER BY id")
    s = settings.get()
    return {
        "version": 1,
        "exportedAt": db.iso(db.now()),
        "todos": [{k: t[k] for k in ("text", "done")} for t in store.todos()[::-1]],
        "notes": [{k: n[k] for k in ("title", "body")} for n in store.notes()[::-1]],
        "memories": [
            {
                "content": m["content"],
                "source": m["source"] if m["source"] in ("user", "agent") else "agent",
            }
            for m in store.memories(limit=100_000)[::-1]
        ],
        "events": [
            {k: e[k] for k in ("title", "startAt", "notes")} for e in store.events()
        ],
        "reminders": [
            {"text": r["text"], "dueAt": r["dueAt"]}
            for r in store.reminders()
            if not r["fired"]
        ],
        "images": [
            {
                "prompt": i["prompt"],
                "mode": i["mode"],
                "mime": i["mime"],
                "data": base64.b64encode(i["data"]).decode(),
                "createdAt": db.iso(i["created"]),
            }
            for i in images
        ],
        "providers": [
            {k: p[k] for k in ("name", "kind", *providers.FIELDS)}
            | {"active": p["id"] == active}
            for p in providers.listing()
        ],
        "projects": [
            {
                "name": p["name"],
                "systemPrompt": p["systemPrompt"],
                "personaName": names.get(p["personaId"]),
            }
            for p in store.things("project")
        ],
        "personas": [
            {
                k: p[k]
                for k in ("name", "avatar", "systemPrompt", "ttsVoice", "memoryScope")
            }
            for p in personas
        ],
        "settings": {k: s[k] for k in SETTINGS},
    }


def _text(value: Any) -> bool:
    return isinstance(value, str) and bool(value.strip())


def _image(i: Row) -> bool:
    if not (_text(i.get("prompt")) and _text(i.get("data"))):
        return False
    try:
        base64.b64decode(i["data"], validate=True)
    except (binascii.Error, ValueError):
        return False
    return i.get("mime") in media.IMAGE_TYPES and i.get("mode") in (
        "programmatic",
        "model",
    )


CHECKS: dict[str, Callable[[Row], bool]] = {
    "todos": lambda t: _text(t.get("text")),
    "notes": lambda n: _text(n.get("title")),
    "memories": lambda m: _text(m.get("content")),
    "events": lambda e: (
        _text(e.get("title")) and db.parse_time(e.get("startAt")) is not None
    ),
    "reminders": lambda r: (
        _text(r.get("text")) and db.parse_time(r.get("dueAt")) is not None
    ),
    "images": _image,
    "providers": lambda p: _text(p.get("name")) and isinstance(p.get("baseUrl"), str),
    "projects": lambda p: _text(p.get("name")),
    "personas": lambda p: _text(p.get("name")),
}


def check(data: Any) -> dict[str, list[Row]]:
    """Everything is checked before anything is written."""
    if not isinstance(data, dict) or not (data.keys() & CHECKS.keys()):
        raise ValueError("This is not a backup file.")
    if data.get("version", 1) != 1:
        raise ValueError(f"Unknown backup version: {data['version']}")
    out = {}
    for name, good in CHECKS.items():
        items = data.get(name)
        items = [] if items is None else items
        if not isinstance(items, list):
            raise ValueError(f"backup.{name} must be a list")
        for n, item in enumerate(items):
            if not isinstance(item, dict) or not good(item):
                raise ValueError(f"backup.{name}[{n}] is malformed")
        out[name] = items
    return out


def _str(value: Any, limit: int = 20_000) -> str:
    return value[:limit] if isinstance(value, str) else ""


def restore(data: Any) -> dict[str, int]:
    found = check(data)
    counts = dict.fromkeys(CHECKS, 0)

    def new(name: str, have: set[Any], key: Any) -> bool:
        if key in have:
            return False
        have.add(key)
        counts[name] += 1
        return True

    have: set[Any] = {t["text"] for t in store.todos()}
    for t in found["todos"]:
        if new("todos", have, t["text"]):
            store.add_todo(t["text"], t.get("done") is True)
    have = {(n["title"], n["body"]) for n in store.notes()}
    for n in found["notes"]:
        if new("notes", have, (n["title"], _str(n.get("body"), 1_000_000))):
            store.add_note(n["title"], _str(n.get("body"), 1_000_000))
    have = {m["content"] for m in store.memories(limit=100_000)}
    for m in found["memories"]:
        if new("memories", have, m["content"].strip()):
            source = "agent" if m.get("source") == "agent" else "user"
            # Straight to the table: one embedding request per memory is too slow.
            db.run(
                "INSERT OR IGNORE INTO memory (fact, ts, source) VALUES (?,?,?)",
                m["content"].strip(),
                db.now(),
                source,
            )
    have = {(e["title"], e["startAt"]) for e in store.events()}
    for e in found["events"]:
        if new("events", have, (e["title"], db.iso(db.parse_time(e["startAt"])))):
            store.add_event(e["title"], e["startAt"], _str(e.get("notes")))
    have = {(r["text"], r["dueAt"]) for r in store.reminders()}
    for r in found["reminders"]:
        due = db.parse_time(r["dueAt"]) or 0
        if due > db.now() and new("reminders", have, (r["text"], db.iso(due))):
            store.add_reminder(r["text"], due)
    have = {
        (i["prompt"], i["mime"], bytes(i["data"]))
        for i in db.rows("SELECT prompt, mime, data FROM jv_images")
    }
    for i in found["images"]:
        raw = base64.b64decode(i["data"])
        if new("images", have, (i["prompt"], i["mime"], raw)):
            made = db.parse_time(i.get("createdAt"))
            media.store_image(i["prompt"], i["mode"], i["mime"], raw, made)

    had_provider = bool(providers.listing())
    have = {(p["name"], p["baseUrl"]) for p in providers.listing()}
    for p in found["providers"]:
        body: Row = {"name": p["name"], "kind": p.get("kind")}
        if body["kind"] not in providers.KINDS:
            body["kind"] = "other"
        for key, default in providers.FIELDS.items():
            if type(p.get(key)) is type(default):
                body[key] = p[key]
        if providers.problems(body, new=True):
            continue
        if new("providers", have, (p["name"], providers.clean_url(p["baseUrl"]))):
            made_id = providers.create(body)["id"]
            if p.get("active") is True and not had_provider:
                providers.set_active(made_id)

    for kind, name in (("persona", "personas"), ("project", "projects")):
        have = {t["name"] for t in store.things(kind)}
        people = {t["name"]: t["id"] for t in store.things("persona")}
        for t in found[name]:
            title = t["name"].strip()[:80]
            if not new(name, have, title):
                continue
            body = {"name": title, "systemPrompt": _str(t.get("systemPrompt"))}
            if kind == "persona":
                body |= {
                    "avatar": _str(t.get("avatar"), 16),
                    "ttsVoice": _str(t.get("ttsVoice"), 64),
                }
                body["memoryScope"] = (
                    "own" if t.get("memoryScope") == "own" else "shared"
                )
            else:
                body["personaId"] = people.get(t.get("personaName"))
            store.save_thing(kind, body)

    _settings(data.get("settings"))
    return counts


def _settings(values: Any) -> None:
    """Only fills in what you have not chosen yourself."""
    if not isinstance(values, dict):
        return
    now = settings.get()
    patch = {
        k: values[k]
        for k in SETTINGS
        if values.get(k) and now[k] == settings.DEFAULTS[k]
    }
    settings.save({k: v for k, v in patch.items() if not settings.problems({k: v})})
