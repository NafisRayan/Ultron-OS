"""AI provider profiles (any OpenAI-compatible service) and which one is active."""

from __future__ import annotations

import json
from typing import Any

from jarvis import bridge, db, settings

KINDS = ("openai", "openrouter", "ollama", "groq", "gemini", "other")
NOT_CONFIGURED = (
    "No AI provider is set up yet. Add one in Settings → Providers. "
    "Google Gemini, Groq and OpenRouter have free keys, and Ollama runs on this PC."
)
FIELDS: dict[str, Any] = {
    "baseUrl": "",
    "model": "",
    "embeddingsModel": "",
    "imageModel": "",
    "videoModel": "",
    "visionCapable": False,
    "toolCapable": True,
    "reasoningCapable": False,
    "contextWindow": 8192,
    "params": {},
}


def clean_url(url: str) -> str:
    return url.strip().rstrip("/")


def problems(body: dict[str, Any], new: bool = False) -> list[str]:
    bad = []
    if new and not str(body.get("name") or "").strip():
        bad.append("name is required")
    if "name" in body and not isinstance(body["name"], str):
        bad.append("name must be text")
    if (new or "kind" in body) and body.get("kind") not in KINDS:
        bad.append(f"kind must be one of {', '.join(KINDS)}")
    if not isinstance(body.get("apiKey", ""), str):
        bad.append("apiKey must be text")
    for key, default in FIELDS.items():
        if key in body and type(body[key]) is not type(default):
            bad.append(f"{key} must be {type(default).__name__}")
    url = body.get("baseUrl")
    if isinstance(url, str) and url and not url.startswith(("http://", "https://")):
        bad.append("Base URL is not a valid http(s) URL")
    window = body.get("contextWindow")
    if isinstance(window, int) and not 512 <= window <= 10_000_000:
        bad.append("contextWindow must be between 512 and 10000000")
    return bad


def _row(r: dict[str, Any]) -> dict[str, Any]:
    return {
        **FIELDS,
        **json.loads(r["data"]),
        "id": r["id"],
        "name": r["name"],
        "kind": r["kind"],
        "apiKey": r["api_key"],
    }


def listing() -> list[dict[str, Any]]:
    return [_row(r) for r in db.rows("SELECT * FROM jv_providers ORDER BY id")]


def find(provider_id: int | None) -> dict[str, Any] | None:
    r = db.one("SELECT * FROM jv_providers WHERE id=?", provider_id)
    return _row(r) if r else None


def create(body: dict[str, Any]) -> dict[str, Any]:
    data = {k: body[k] for k in FIELDS if k in body}
    data["baseUrl"] = clean_url(data.get("baseUrl", ""))
    new = db.insert(
        "jv_providers",
        name=body["name"].strip()[:128],
        kind=body["kind"],
        data=json.dumps(data),
        api_key=body.get("apiKey", "").strip(),
    )
    return find(new) or {}


def change(provider_id: int, body: dict[str, Any]) -> dict[str, Any] | None:
    old = find(provider_id)
    if not old:
        return None
    data = {k: body.get(k, old[k]) for k in FIELDS}
    data["baseUrl"] = clean_url(data["baseUrl"])
    key = body.get("apiKey", "").strip()
    # A stored key belongs to its address: never send it to a different one.
    if not key and data["baseUrl"] == old["baseUrl"]:
        key = old["apiKey"]
    db.update(
        "jv_providers",
        provider_id,
        name=str(body.get("name") or old["name"]).strip()[:128],
        kind=body.get("kind", old["kind"]),
        data=json.dumps(data),
        api_key=key,
    )
    return find(provider_id)


def set_active(provider_id: int) -> bool:
    if not find(provider_id):
        return False
    with db.tx() as con:
        con.execute(
            "INSERT OR REPLACE INTO jv_settings VALUES ('activeProviderId',?)",
            (str(provider_id),),
        )
    return True


def configured(p: dict[str, Any]) -> bool:
    return bool(p["baseUrl"] and p["model"] and (p["apiKey"] or keyless(p)))


def keyless(p: dict[str, Any]) -> bool:
    return p["kind"] == "ollama" or p["baseUrl"].startswith(
        ("http://127.0.0.1", "http://localhost")
    )


def active() -> dict[str, Any]:
    """The chosen profile, else the first one, else what Ultron itself uses."""
    r = db.one("SELECT v FROM jv_settings WHERE k='activeProviderId'")
    chosen = find(int(r["v"])) if r else None
    if chosen:
        return chosen
    if all_profiles := listing():
        return all_profiles[0]
    s = settings.get()
    base = {**FIELDS, "id": None, "name": "Default", "kind": "other", "apiKey": ""}
    if s["baseUrl"]:
        return base | {k: s[k] for k in (*FIELDS, "apiKey") if k in s}
    try:
        brain = bridge.get().brain()
    except Exception:  # Ultron's own provider is a convenience, never a must
        brain = None
    return (
        {**base, "name": "Ultron", "contextWindow": 32_768, **brain} if brain else base
    )


def set_model(model: str) -> None:
    p = active()
    if p["id"] is not None:
        change(p["id"], {"model": model})
    else:
        settings.save({"model": model})


def public(p: dict[str, Any], active_id: int | None) -> dict[str, Any]:
    return {
        **p,
        "apiKey": "",
        "apiKeySet": bool(p["apiKey"]),
        "active": p["id"] == active_id,
    }
