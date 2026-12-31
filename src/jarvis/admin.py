"""Usage, storage, health and the first-run checklist."""

from __future__ import annotations

import logging
import os
import platform
import re
import time
from collections import deque
from datetime import datetime
from typing import Any

import httpx

from jarvis import config, db, google, llm, providers, settings, store

Row = dict[str, Any]
STARTED = time.time()
MONTH_S = 30 * 86400


class LogKeeper(logging.Handler):
    """The last 200 log lines of this package, for the problem report."""

    def __init__(self) -> None:
        super().__init__(logging.INFO)
        self.lines: deque[Row] = deque(maxlen=200)

    def emit(self, record: logging.LogRecord) -> None:
        text = re.sub(
            r"(?i)(bearer\s+|key[=:]\s*|token[=:]\s*)\S+|\b(?:sk|gsk|tvly|AIza)[\w-]{12,}",
            "[hidden]",
            record.getMessage(),
        )
        self.lines.append(
            {
                "at": db.iso(record.created),
                "level": record.levelname.lower(),
                "msg": text[:500],
            }
        )


logs = LogKeeper()


def usage() -> Row:
    since = db.now() - MONTH_S
    sums = (
        "COUNT(*) requests, COALESCE(SUM(prompt_tokens),0) promptTokens,"
        " COALESCE(SUM(completion_tokens),0) completionTokens"
    )
    where = "FROM jv_usage WHERE created>?"
    by_day = f"SELECT date(created,'unixepoch','localtime') day, {sums} {where} GROUP BY day ORDER BY day"
    by_route = (
        f"SELECT route, {sums}, CAST(AVG(duration_ms) AS INTEGER) avgDurationMs {where}"
        " GROUP BY route ORDER BY requests DESC"
    )
    return {
        "since": db.iso(since),
        "totals": db.one(f"SELECT {sums} {where}", since),
        "byDay": db.rows(by_day, since),
        "byRoute": db.rows(by_route, since),
    }


def _unused_media(kind: str) -> int:
    """Pictures or clips older than 30 days that no message or film shows."""
    used: set[int] = set()
    for r in db.rows("SELECT content, message FROM jv_messages"):
        text = f"{r['content']} {r['message'] or ''}"
        used |= {int(n) for n in re.findall(rf"/api/{kind}/(\d+)", text)}
    if kind == "videos":
        for r in db.rows("SELECT scenes FROM jv_films"):
            used |= {s["videoId"] for s in db.loads(r["scenes"], []) if "videoId" in s}
    old = db.rows(f"SELECT id FROM jv_{kind} WHERE created<?", db.now() - MONTH_S)
    return sum(r["id"] not in used for r in old)


ORPHANS = "FROM jv_chunks WHERE document_id NOT IN (SELECT id FROM jv_documents)"


def storage() -> Row:
    sizes = {
        "messages": "LENGTH(content)+LENGTH(COALESCE(message,''))",
        "documents": "LENGTH(name)",
        "chunks": "LENGTH(content)+LENGTH(COALESCE(embedding,''))",
        "images": "LENGTH(data)",
        "videos": "0",
        "films": "LENGTH(scenes)",
        "inbox": "LENGTH(content)+COALESCE(LENGTH(data),0)",
        "notes": "LENGTH(title)+LENGTH(body)",
    }
    tables = []
    for name, size in sizes.items():
        r = db.one(f"SELECT COUNT(*) n, COALESCE(SUM({size}),0) b FROM jv_{name}") or {}
        tables.append({"table": name, "rows": r["n"], "bytes": r["b"]})
        if name == "videos":
            files = config.sub_dir("videos").iterdir()
            tables[-1]["bytes"] = sum(f.stat().st_size for f in files if f.is_file())
    return {
        "tables": tables,
        "orphans": {
            "chunks": (db.one(f"SELECT COUNT(*) n {ORPHANS}") or {})["n"],
            "images": _unused_media("images"),
            "videos": _unused_media("videos"),
        },
    }


def clean() -> Row:
    from jarvis import inbox

    return {
        "deleted": {"chunks": db.run(f"DELETE {ORPHANS}"), "inbox items": inbox.purge()}
    }


def _health(p: Row) -> Row:
    if not providers.configured(p):
        return {"ok": False, "latencyMs": 0, "error": "not configured"}
    start = time.monotonic()
    error = None
    try:
        r = httpx.get(f"{p['baseUrl']}/models", headers=llm._headers(p), timeout=8)
        if r.status_code != 200:
            error = f"HTTP {r.status_code}"
    except httpx.HTTPError as exc:
        error = type(exc).__name__
    out: Row = {
        "ok": error is None,
        "latencyMs": int((time.monotonic() - start) * 1000),
    }
    return out if error is None else out | {"error": error}


def diagnostics() -> Row:
    import psutil

    p = providers.active()
    last = db.one("SELECT MAX(last_run) t FROM jv_tasks") or {}
    try:
        from importlib.metadata import version

        number = version("ultron")
    except Exception:
        number = "dev"
    size = os.path.getsize(db.path())
    return {
        "app": {"name": config.name(), "version": number, "commit": ""},
        "runtime": {
            "python": platform.python_version(),
            "platform": platform.platform(),
            "cpus": os.cpu_count(),
            "memoryGB": round(psutil.virtual_memory().total / 1024**3, 1),
            "uptimeMin": int((time.time() - STARTED) / 60),
            "db": "sqlite",
            "dbBytes": size,
        },
        "provider": {"name": p["name"], "model": p["model"], "health": _health(p)},
        "lastCron": db.iso(last.get("t")),
        "logs": list(logs.lines)[-100:],
    }


# --- first run -----------------------------------------------------------------------

PICKS: dict[str, Row] = {
    "voice": {"micMode": "auto"},
    "research": {},
    "images": {"imageEnhance": True, "imageSafety": True},
    "writing": {},
    "email": {},
}


def setup() -> Row:
    s = settings.get()
    ready = providers.configured(providers.active())
    try:
        mail = google.mail_connected()
    except Exception:
        mail = False
    list_ = [
        ("provider", "Connect an AI provider", ready),
        ("google", "Connect Gmail or Google", mail),
        (
            "memory",
            f"Teach {config.name()} something about you",
            bool(store.memories(limit=1)),
        ),
        ("project", "Create a project", bool(store.things("project"))),
    ]
    checklist = [{"id": i, "label": label, "done": done} for i, label, done in list_]
    return {
        "showWizard": not ready and not s["setupDone"],
        "setupDone": s["setupDone"],
        "featurePicks": s["featurePicks"],
        "checklist": checklist,
        "progress": round(100 * sum(c["done"] for c in checklist) / len(checklist)),
    }


def save_setup(picks: list[str] | None, done: bool | None) -> None:
    patch: Row = {}
    if picks is not None:
        patch["featurePicks"] = [p for p in picks if p in PICKS]
        for p in patch["featurePicks"]:
            patch |= PICKS[p]
    if done is not None:
        patch["setupDone"] = done
    settings.save(patch)


def guide_answer(question: str) -> str:
    from pathlib import Path

    guide = Path(__file__).with_name("guide.md").read_text(encoding="utf-8")
    return llm.generate(
        f"You are the in-app guide for {config.name()}. Answer the user's how-to question in at most 6 short "
        "sentences, using ONLY this user guide. If the guide does not cover it, say so and suggest the closest "
        f"feature.\n\n--- USER GUIDE ---\n{guide[:30_000]}",
        question,
        700,
        "guide",
    )


def local_time(text: str | None) -> datetime:
    """The browser's clock, when it sent a usable one."""
    try:
        return datetime.fromisoformat((text or "").replace("Z", "+00:00"))
    except ValueError:
        return datetime.now()
