"""Skills: folders with a SKILL.md that teach the assistant a routine."""

from __future__ import annotations

import re
import shutil
from pathlib import Path
from typing import Any
from urllib.parse import quote

from jarvis import config, db, settings, web


def _dirs() -> tuple[Path, Path]:
    return config.sub_dir("skills"), config.BUNDLED_SKILLS


def slug(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")


def parse(raw: str, fallback: str = "") -> dict[str, str] | None:
    found = re.match(r"---\r?\n(.*?)\r?\n---\r?\n?(.*)", raw, re.S)
    if not found:
        return None

    def field(key: str) -> str:
        hit = re.search(rf"^{key}\s*:\s*(.+)$", found[1], re.M)
        return hit[1].strip().strip("\"'") if hit else ""

    name = field("name") or fallback
    body = found[2].strip()
    if not name or not body:
        return None
    return {"name": name, "description": field("description"), "instructions": body}


def listing() -> list[dict[str, str]]:
    """Yours first, then the ones that came with the app (yours replace same names)."""
    out: dict[str, dict[str, str]] = {}
    hidden = _removed()
    for folder in _dirs():
        for file in sorted(folder.glob("*/SKILL.md")):
            try:
                skill = parse(file.read_text(encoding="utf-8"), file.parent.name)
            except OSError:
                continue
            if skill and not (
                folder == config.BUNDLED_SKILLS and skill["name"] in hidden
            ):
                out.setdefault(slug(skill["name"]), skill)
    return list(out.values())


def _removed() -> list[str]:
    r = db.one("SELECT v FROM jv_settings WHERE k='removedSkills'")
    return db.loads(r["v"], []) if r else []


def disabled() -> list[str]:
    return [
        s for s in db.loads(settings.get()["disabledSkills"], []) if isinstance(s, str)
    ]


def enabled() -> list[dict[str, str]]:
    off = disabled()
    return [s for s in listing() if s["name"] not in off]


def install(repo: str, ref: str = "main", path: str = "SKILL.md") -> str:
    if not re.fullmatch(r"[A-Za-z0-9][\w.-]*/[\w.-]+", repo):
        raise ValueError("repo must look like owner/repo")
    if ".." in f"{ref}/{path}".split("/"):
        raise ValueError("path must stay inside the repo")
    url = "https://raw.githubusercontent.com/" + "/".join(map(quote, (repo, ref, path)))
    r = web.fetch(url, timeout=30, max_bytes=200_000)
    if r.status_code != 200:
        raise ValueError(f"GitHub answered {r.status_code} for {repo}/{path}")
    skill = parse(r.text)
    if not skill or not slug(skill["name"]):
        raise ValueError(
            "Not a skill: it needs a --- block with a name, then instructions"
        )
    folder = config.sub_dir("skills") / slug(skill["name"])
    folder.mkdir(exist_ok=True)
    (folder / "SKILL.md").write_text(r.text, encoding="utf-8")
    return skill["name"]


def remove(name: str) -> bool:
    if not any(s["name"] == name for s in listing()):
        return False
    folder = config.sub_dir("skills") / slug(name)
    if slug(name) and folder.is_dir():
        shutil.rmtree(folder)
    else:  # came with the app: hide it, the file stays
        import json

        hidden = json.dumps([*_removed(), name])
        db.run("INSERT OR REPLACE INTO jv_settings VALUES ('removedSkills',?)", hidden)
    return True


def tool_names(skills: list[dict[str, str]]) -> dict[str, dict[str, Any]]:
    """Names for the model; two skills with the same short name both stay."""
    out: dict[str, dict[str, Any]] = {}
    for skill in skills:
        base = "skill_" + slug(skill["name"]).replace("-", "_")[:50]
        name, n = base, 2
        while name in out:
            name, n = f"{base}_{n}", n + 1
        out[name] = skill
    return out
