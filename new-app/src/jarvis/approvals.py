"""The list of actions waiting for your yes.

The server keeps the exact tool and input it asked about. An answer from the
browser only names an id: what runs is always the stored input, once, and only
within 30 minutes.
"""

from __future__ import annotations

import json
from typing import Any

from jarvis import db

TTL_S = 30 * 60


def ask(approval_id: str, call_id: str, tool: str, args: dict[str, Any]) -> None:
    db.run("DELETE FROM jv_approvals WHERE issued<?", db.now() - 7 * 86400)
    db.insert(
        "jv_approvals",
        id=approval_id,
        call_id=call_id,
        tool=tool,
        input=json.dumps(args),
        issued=db.now(),
    )


def take(approval_id: str, call_id: str, tool: str) -> dict[str, Any] | None:
    """The stored input, or None when unknown, too old or already answered."""
    with db.tx() as con:
        r = con.execute(
            "UPDATE jv_approvals SET used=? WHERE id=? AND call_id=? AND tool=?"
            " AND used IS NULL AND issued>? RETURNING input",
            (db.now(), approval_id, call_id, tool, db.now() - TTL_S),
        ).fetchone()
    return json.loads(r["input"]) if r else None
