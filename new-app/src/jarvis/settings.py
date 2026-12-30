"""Settings for the JARVIS screens, one key per row in `jv_settings`."""

from __future__ import annotations

import json
from typing import Any

from jarvis import db

DEFAULTS: dict[str, Any] = {
    "baseUrl": "",
    "apiKey": "",
    "model": "",
    "visionCapable": False,
    "toolCapable": True,
    "embeddingsModel": "",
    "imageMode": "programmatic",
    "imageModel": "",
    "videoModel": "",
    "imageEnhance": True,
    "imageSafety": True,
    "ttsVoice": "bm_daniel",
    "sttApiKey": "",
    "sttEngine": "local",
    "sttLanguage": "en",
    "micMode": "auto",
    "searchProvider": "free",
    "searchApiKey": "",
    "location": "",
    "rssFeeds": [
        "https://feeds.bbci.co.uk/news/world/rss.xml",
        "https://www.theguardian.com/world/rss",
        "https://feeds.arstechnica.com/arstechnica/index",
        "https://feeds.npr.org/1001/rss.xml",
    ],
    "disabledSkills": "[]",
    "setupDone": False,
    "featurePicks": [],
    "uiLanguage": "en",
}
SECRETS = ("apiKey", "sttApiKey", "searchApiKey")
CHOICES = {
    "imageMode": ("programmatic", "model"),
    "searchProvider": ("free", "tavily", "brave"),
    "sttEngine": ("local", "browser"),
    "micMode": ("hold", "tap", "auto", "handsfree"),
}


def get() -> dict[str, Any]:
    stored = {
        r["k"]: json.loads(r["v"]) for r in db.rows("SELECT k, v FROM jv_settings")
    }
    return {**DEFAULTS, **{k: v for k, v in stored.items() if k in DEFAULTS}}


def public() -> dict[str, Any]:
    """Settings as the interface may see them: keys blank, with a `*Set` flag."""
    out = get()
    for key in SECRETS:
        out[f"{key}Set"] = bool(out[key])
        out[key] = ""
    return out


def problems(patch: dict[str, Any]) -> list[str]:
    bad = []
    for key, value in patch.items():
        if key not in DEFAULTS:
            continue
        default = DEFAULTS[key]
        if type(value) is not type(default):
            bad.append(f"{key} must be {type(default).__name__}")
        elif key in CHOICES and value not in CHOICES[key]:
            bad.append(f"{key} must be one of {', '.join(CHOICES[key])}")
        elif isinstance(value, str) and len(value) > 20_000:
            bad.append(f"{key} is too long")
        elif isinstance(value, list) and not all(
            isinstance(v, str) and len(v) <= 2048 for v in value
        ):
            bad.append(f"{key} must be a list of text")
        elif key == "rssFeeds" and not all(
            v.startswith(("http://", "https://")) for v in value
        ):
            bad.append("every feed must be an http(s) address")
    return bad


def save(patch: dict[str, Any]) -> None:
    """Store known keys. A blank secret means "keep the one I have"."""
    with db.tx() as con:
        for key, value in patch.items():
            if key in DEFAULTS and not (key in SECRETS and not value):
                con.execute(
                    "INSERT OR REPLACE INTO jv_settings VALUES (?,?)",
                    (key, json.dumps(value)),
                )
