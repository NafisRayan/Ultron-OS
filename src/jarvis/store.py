"""Todos, notes, events, memories, reminders, projects and personas."""

from __future__ import annotations

import json
from typing import Any

from jarvis import db, llm

Row = dict[str, Any]


# --- todos, notes, events -----------------------------------------------------


def _todo(r: Row) -> Row:
    return {
        "id": r["id"],
        "text": r["text"],
        "done": bool(r["done"]),
        "createdAt": db.iso(r["created"]),
        "completedAt": db.iso(r["completed"]),
    }


def todos() -> list[Row]:
    return [_todo(r) for r in db.rows("SELECT * FROM jv_todos ORDER BY id DESC")]


def add_todo(text: str, done: bool = False) -> Row:
    now = db.now()
    new = db.insert(
        "jv_todos", text=text, done=done, created=now, completed=now if done else None
    )
    return _todo(db.one("SELECT * FROM jv_todos WHERE id=?", new) or {})


def change_todo(
    todo_id: int, text: str | None = None, done: bool | None = None
) -> Row | None:
    values: Row = {}
    if text is not None:
        values["text"] = text
    if done is not None:
        values |= {"done": done, "completed": db.now() if done else None}
    if not db.update("jv_todos", todo_id, **values):
        return None
    return _todo(db.one("SELECT * FROM jv_todos WHERE id=?", todo_id) or {})


def _note(r: Row) -> Row:
    return {
        "id": r["id"],
        "title": r["title"],
        "body": r["body"],
        "createdAt": db.iso(r["created"]),
    }


def notes(query: str = "") -> list[Row]:
    if not query:
        return [_note(r) for r in db.rows("SELECT * FROM jv_notes ORDER BY id DESC")]
    like = db.like(query)
    sql = r"SELECT * FROM jv_notes WHERE title LIKE ? ESCAPE '\' OR body LIKE ? ESCAPE '\' ORDER BY id DESC LIMIT 20"
    return [_note(r) for r in db.rows(sql, like, like)]


def add_note(title: str, body: str = "") -> Row:
    new = db.insert("jv_notes", title=title, body=body, created=db.now())
    return _note(db.one("SELECT * FROM jv_notes WHERE id=?", new) or {})


def change_note(note_id: int, **values: str) -> Row | None:
    if not db.update("jv_notes", note_id, **values):
        return None
    return _note(db.one("SELECT * FROM jv_notes WHERE id=?", note_id) or {})


def events() -> list[Row]:
    found = db.rows("SELECT id, title, start_at startAt, notes FROM jv_events")
    return sorted(found, key=lambda e: db.parse_time(e["startAt"]) or 0)


def add_event(title: str, start_at: str, notes: str = "") -> Row:
    when = db.parse_time(start_at)
    if when is None:
        raise ValueError(
            f"Invalid time: {start_at}. Use ISO 8601, e.g. 2027-01-15T18:00"
        )
    text = db.iso(when) or ""
    new = db.insert("jv_events", title=title, start_at=text, notes=notes)
    return {"id": new, "title": title, "startAt": text, "notes": notes}


def next_event() -> Row | None:
    now = db.now()
    for e in events():
        if (db.parse_time(e["startAt"]) or 0) >= now:
            return {"title": e["title"], "startAt": e["startAt"]}
    return None


# --- memories (Ultron's table; a persona with its own memory has its own) ------


def memories(persona_id: int | None = None, limit: int = 500) -> list[Row]:
    if persona_id:
        found = db.rows(
            "SELECT id, fact, ts, 'agent' source, NULL embedding FROM jv_persona_memory"
            " WHERE persona_id=? ORDER BY id DESC LIMIT ?",
            persona_id,
            limit,
        )
    else:
        found = db.rows("SELECT * FROM memory ORDER BY id DESC LIMIT ?", limit)
    return [
        {
            "id": r["id"],
            "content": r["fact"],
            "source": r["source"] or "agent",
            "createdAt": db.iso(r["ts"]),
            "_vector": db.loads(r["embedding"], []),
        }
        for r in found
    ]


def remember(text: str, source: str = "agent", persona_id: int | None = None) -> Row:
    text = text.strip()
    if not text:
        raise ValueError("Memory content was empty.")
    if persona_id:
        new = db.insert(
            "jv_persona_memory", persona_id=persona_id, fact=text, ts=db.now()
        )
    else:
        old = db.one("SELECT id FROM memory WHERE fact=?", text)
        if old:
            new = old["id"]
        else:
            vector = llm.embed([text])
            new = db.insert(
                "memory",
                fact=text,
                ts=db.now(),
                source=source,
                embedding=json.dumps(vector[0]) if vector else None,
            )
    return {"id": new, "content": text, "source": source, "createdAt": db.iso(db.now())}


def search_memories(query: str = "", persona_id: int | None = None) -> list[Row]:
    found = memories(persona_id, 200)
    query = query.strip()
    ranked = found
    if query:
        vector = llm.embed([query]) if any(m["_vector"] for m in found) else None
        ranked = []
        if vector:
            scored = [
                (llm.cosine(vector[0], m["_vector"]), m) for m in found if m["_vector"]
            ]
            scored.sort(key=lambda x: -x[0])
            ranked = [m for score, m in scored if score > 0.25]
        if not ranked:
            words = [w for w in query.lower().split() if len(w) > 2] or [query.lower()]
            ranked = [m for m in found if any(w in m["content"].lower() for w in words)]
    return [
        {"id": m["id"], "content": m["content"], "at": m["createdAt"]}
        for m in ranked[:20]
    ]


# --- reminders (Ultron's table) -------------------------------------------------


def _reminder(r: Row) -> Row:
    return {
        "id": r["id"],
        "text": r["text"],
        "dueAt": db.iso(r["due"]),
        "fired": bool(r["done"]),
    }


def reminders() -> list[Row]:
    return [
        _reminder(r)
        for r in db.rows("SELECT * FROM reminders ORDER BY due DESC LIMIT 200")
    ]


def add_reminder(text: str, due: float) -> Row:
    new = db.insert("reminders", due=due, text=text)
    return _reminder({"id": new, "text": text, "due": due, "done": 0})


# --- projects and personas ------------------------------------------------------


def _project(r: Row) -> Row:
    return {
        "id": r["id"],
        "name": r["name"],
        "systemPrompt": r["system_prompt"],
        "providerId": r["provider_id"],
        "personaId": r["persona_id"],
        "createdAt": db.iso(r["created"]),
    }


def _persona(r: Row) -> Row:
    return {
        "id": r["id"],
        "name": r["name"],
        "avatar": r["avatar"],
        "systemPrompt": r["system_prompt"],
        "ttsVoice": r["tts_voice"],
        "providerId": r["provider_id"],
        "memoryScope": r["memory_scope"],
        "createdAt": db.iso(r["created"]),
    }


PROJECT_COLUMNS = {
    "name": "name",
    "systemPrompt": "system_prompt",
    "providerId": "provider_id",
    "personaId": "persona_id",
}
PERSONA_COLUMNS = {
    "name": "name",
    "avatar": "avatar",
    "systemPrompt": "system_prompt",
    "ttsVoice": "tts_voice",
    "providerId": "provider_id",
    "memoryScope": "memory_scope",
}
KINDS = {
    "project": ("jv_projects", PROJECT_COLUMNS, _project),
    "persona": ("jv_personas", PERSONA_COLUMNS, _persona),
}


def things(kind: str) -> list[Row]:
    table, _, show = KINDS[kind]
    return [show(r) for r in db.rows(f"SELECT * FROM {table} ORDER BY id")]


def thing(kind: str, row_id: int | None) -> Row | None:
    table, _, show = KINDS[kind]
    r = db.one(f"SELECT * FROM {table} WHERE id=?", row_id)
    return show(r) if r else None


def save_thing(kind: str, body: Row, row_id: int | None = None) -> Row | None:
    table, columns, _ = KINDS[kind]
    values: Row = {}
    for key, column in columns.items():
        if key not in body:
            continue
        value = body[key]
        if key in ("providerId", "personaId"):
            if value is not None and (type(value) is not int or value < 1):
                raise ValueError(f"{key} must be a number")
        elif not isinstance(value, str):
            raise ValueError(f"{key} must be text")
        elif key == "name":
            value = value.strip()[:80]
            if not value:
                raise ValueError("name is required")
        elif key == "memoryScope" and value not in ("shared", "own"):
            raise ValueError("memoryScope must be shared or own")
        values[column] = value[:20_000] if isinstance(value, str) else value
    if row_id is None:
        if "name" not in values:
            raise ValueError("name is required")
        row_id = db.insert(table, **values, created=db.now())
    elif not db.update(table, row_id, **values):
        return None
    return thing(kind, row_id)


def delete_thing(kind: str, row_id: int) -> bool:
    if not db.delete(KINDS[kind][0], row_id):
        return False
    if kind == "persona":
        db.run("UPDATE jv_projects SET persona_id=NULL WHERE persona_id=?", row_id)
        db.run("DELETE FROM jv_persona_memory WHERE persona_id=?", row_id)
    else:  # its documents stay, open to every chat
        db.run("UPDATE jv_documents SET project_id=NULL WHERE project_id=?", row_id)
    return True
