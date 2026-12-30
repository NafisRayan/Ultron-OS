"""Names and folders."""

from __future__ import annotations

import json
import os
from functools import lru_cache
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BUNDLED_SKILLS = Path(__file__).with_name("skills")


@lru_cache
def product() -> dict[str, str]:
    """The product name lives in one file, `product.json`, shared with the UI."""
    for path in (ROOT / "product.json", Path(__file__).with_name("product.json")):
        try:
            return json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
    return {"name": "ULTRON OS", "tagline": ""}


def name() -> str:
    return product()["name"]


def data_dir() -> Path:
    """Ultron's config folder, found the same way `ultron.core.paths` does."""
    if home := os.environ.get("OPENJARVIS_HOME"):
        path = Path(home).expanduser()
    elif xdg := os.environ.get("XDG_DATA_HOME"):
        path = Path(xdg).expanduser() / "openjarvis"
    else:
        path = Path.home() / ".openjarvis"
    path.mkdir(parents=True, exist_ok=True)
    return path


def sub_dir(name: str) -> Path:
    path = data_dir() / "jarvis" / name
    path.mkdir(parents=True, exist_ok=True)
    return path
