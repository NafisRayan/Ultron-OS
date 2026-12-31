"""The one local database: Ultron's `ultron.db`, plus tables prefixed `jv_`.

`memory` and `reminders` are Ultron's own tables, shared on purpose: what you
tell the voice assistant is also known in chat. Times are stored as Unix
seconds and sent as ISO text.
"""

from __future__ import annotations

import json
import sqlite3
import threading
import time
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import datetime, timezone
from typing import Any

from jarvis.config import data_dir

_lock = threading.RLock()
_ready: set[str] = set()

SCHEMA = """
CREATE TABLE IF NOT EXISTS memory (id INTEGER PRIMARY KEY, fact TEXT UNIQUE, ts REAL);
CREATE TABLE IF NOT EXISTS reminders (id INTEGER PRIMARY KEY, due REAL, text TEXT, done INTEGER DEFAULT 0);
CREATE TABLE IF NOT EXISTS jv_settings (k TEXT PRIMARY KEY, v TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS jv_messages (id INTEGER PRIMARY KEY AUTOINCREMENT, client_id TEXT UNIQUE,
  role TEXT NOT NULL, content TEXT NOT NULL, message TEXT, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_approvals (id TEXT PRIMARY KEY, call_id TEXT NOT NULL, tool TEXT NOT NULL,
  input TEXT NOT NULL, issued REAL NOT NULL, used REAL);
CREATE TABLE IF NOT EXISTS jv_providers (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, kind TEXT NOT NULL,
  data TEXT NOT NULL, api_key TEXT NOT NULL DEFAULT '');
CREATE TABLE IF NOT EXISTS jv_personas (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, avatar TEXT NOT NULL DEFAULT '',
  system_prompt TEXT NOT NULL DEFAULT '', tts_voice TEXT NOT NULL DEFAULT '', provider_id INTEGER,
  memory_scope TEXT NOT NULL DEFAULT 'shared', created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_projects (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
  system_prompt TEXT NOT NULL DEFAULT '', provider_id INTEGER, persona_id INTEGER, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_todos (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, done INTEGER NOT NULL DEFAULT 0,
  created REAL NOT NULL, completed REAL);
CREATE TABLE IF NOT EXISTS jv_notes (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, body TEXT NOT NULL DEFAULT '', created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_events (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, start_at TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '');
CREATE TABLE IF NOT EXISTS jv_persona_memory (id INTEGER PRIMARY KEY AUTOINCREMENT, persona_id INTEGER NOT NULL, fact TEXT NOT NULL, ts REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_posted_reminders (id INTEGER PRIMARY KEY);
CREATE TABLE IF NOT EXISTS jv_documents (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, mime TEXT NOT NULL,
  project_id INTEGER, size INTEGER NOT NULL, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_chunks (id INTEGER PRIMARY KEY AUTOINCREMENT, document_id INTEGER NOT NULL, content TEXT NOT NULL, embedding TEXT);
CREATE INDEX IF NOT EXISTS jv_chunks_doc ON jv_chunks(document_id);
CREATE TABLE IF NOT EXISTS jv_inbox (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, content TEXT NOT NULL DEFAULT '',
  name TEXT NOT NULL DEFAULT '', mime TEXT NOT NULL DEFAULT '', data BLOB, created REAL NOT NULL, consumed REAL);
CREATE TABLE IF NOT EXISTS jv_tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, kind TEXT NOT NULL, cron TEXT NOT NULL,
  prompt TEXT NOT NULL DEFAULT '', enabled INTEGER NOT NULL DEFAULT 1, last_run REAL, last_result TEXT NOT NULL DEFAULT '',
  audio BLOB, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_rules (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, when_text TEXT NOT NULL, then_text TEXT NOT NULL,
  trigger_source TEXT, enabled INTEGER NOT NULL DEFAULT 1, last_checked REAL, last_result TEXT NOT NULL DEFAULT '');
CREATE TABLE IF NOT EXISTS jv_runs (id INTEGER PRIMARY KEY AUTOINCREMENT, rule_id INTEGER NOT NULL, ok INTEGER NOT NULL, result TEXT NOT NULL, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_images (id INTEGER PRIMARY KEY AUTOINCREMENT, prompt TEXT NOT NULL, mode TEXT NOT NULL, mime TEXT NOT NULL,
  data BLOB NOT NULL, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_videos (id INTEGER PRIMARY KEY AUTOINCREMENT, prompt TEXT NOT NULL, model TEXT NOT NULL, seconds TEXT NOT NULL,
  mime TEXT NOT NULL, file TEXT NOT NULL, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_video_jobs (id INTEGER PRIMARY KEY AUTOINCREMENT, job_id TEXT UNIQUE NOT NULL, prompt TEXT NOT NULL,
  model TEXT NOT NULL, seconds TEXT NOT NULL, provider_id INTEGER, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_films (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, scenes TEXT NOT NULL, status TEXT NOT NULL, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS jv_mcp (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, transport TEXT NOT NULL, url TEXT NOT NULL,
  headers TEXT NOT NULL DEFAULT '{}', enabled INTEGER NOT NULL DEFAULT 1, write_tools TEXT NOT NULL DEFAULT '["*"]', oauth TEXT NOT NULL DEFAULT '{}');
CREATE TABLE IF NOT EXISTS jv_usage (id INTEGER PRIMARY KEY AUTOINCREMENT, route TEXT NOT NULL, model TEXT NOT NULL,
  prompt_tokens INTEGER NOT NULL, completion_tokens INTEGER NOT NULL, duration_ms INTEGER NOT NULL, created REAL NOT NULL);
"""


def path() -> str:
    return str(data_dir() / "ultron.db")


def _connect() -> sqlite3.Connection:
    file = path()
    con = sqlite3.connect(file, timeout=10)
    con.row_factory = sqlite3.Row
    if file not in _ready:
        con.executescript(SCHEMA)
        # Extra columns on Ultron's table; Ultron names its columns on insert.
        have = {r["name"] for r in con.execute("PRAGMA table_info(memory)")}
        for column in ("source TEXT", "embedding TEXT"):
            if column.split()[0] not in have:
                con.execute(f"ALTER TABLE memory ADD COLUMN {column}")
        con.commit()
        _ready.add(file)
    return con


@contextmanager
def tx() -> Iterator[sqlite3.Connection]:
    """One transaction: commits at the end, rolls back on any error."""
    with _lock:
        con = _connect()
        try:
            with con:
                yield con
        finally:
            con.close()


def rows(sql: str, *args: Any) -> list[dict[str, Any]]:
    with tx() as con:
        return [dict(r) for r in con.execute(sql, args)]


def one(sql: str, *args: Any) -> dict[str, Any] | None:
    found = rows(sql, *args)
    return found[0] if found else None


def insert(table: str, **values: Any) -> int:
    marks = ",".join("?" * len(values))
    with tx() as con:
        cur = con.execute(
            f"INSERT INTO {table} ({','.join(values)}) VALUES ({marks})",
            tuple(values.values()),
        )
        return int(cur.lastrowid or 0)


def update(table: str, row_id: int, **values: Any) -> bool:
    if not values:
        return one(f"SELECT id FROM {table} WHERE id=?", row_id) is not None
    sets = ",".join(f"{k}=?" for k in values)
    return run(f"UPDATE {table} SET {sets} WHERE id=?", *values.values(), row_id) > 0


def run(sql: str, *args: Any) -> int:
    """Run one statement; returns how many rows changed."""
    with tx() as con:
        return con.execute(sql, args).rowcount


def delete(table: str, row_id: int) -> bool:
    return run(f"DELETE FROM {table} WHERE id=?", row_id) > 0


def iso(ts: float | None) -> str | None:
    if ts is None:
        return None
    text = datetime.fromtimestamp(ts, timezone.utc).isoformat(timespec="milliseconds")
    return text.replace("+00:00", "Z")


def parse_time(text: Any) -> float | None:
    """Unix time for ISO text. A time without a zone is this PC's local time."""
    if not isinstance(text, str) or not text.strip():
        return None
    try:
        return datetime.fromisoformat(text.strip()).timestamp()
    except (ValueError, OverflowError, OSError):
        return None


def now() -> float:
    return time.time()


def like(text: str) -> str:
    """A LIKE pattern for *text* anywhere; use with ESCAPE '\\'."""
    safe = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return f"%{safe}%"


def loads(text: str | None, default: Any) -> Any:
    try:
        value = json.loads(text or "")
    except ValueError:
        return default
    return value if isinstance(value, type(default)) else default
