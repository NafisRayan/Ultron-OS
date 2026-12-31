"""Headlines from RSS, Atom and RDF feeds."""

from __future__ import annotations

import logging
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlsplit
from xml.etree import ElementTree

from jarvis import web
from jarvis.search import strip_tags

log = logging.getLogger(__name__)


def parse(xml: bytes, source: str) -> list[dict[str, str]]:
    if b"<!ENTITY" in xml:
        raise ValueError("feed declares entities")
    out = []
    for item in ElementTree.fromstring(xml).iter():
        if item.tag.rsplit("}")[-1] not in ("item", "entry"):
            continue
        got: dict[str, str] = {}
        for child in item:
            tag = child.tag.rsplit("}")[-1]
            value = (child.text or "").strip() or child.get("href", "")
            if value:
                got.setdefault(tag, value)
        summary = got.get("description") or got.get("summary") or got.get("content", "")
        out.append(
            {
                "title": strip_tags(got.get("title", "")),
                "link": got.get("link", ""),
                "summary": strip_tags(summary)[:300],
                "source": source,
                "date": got.get("pubDate") or got.get("updated") or got.get("date", ""),
            }
        )
    return [i for i in out if i["title"]][:20]


def _one(url: str) -> list[dict[str, str]]:
    try:
        r = web.fetch(url, timeout=10, max_bytes=5_000_000)
        if r.status_code != 200:
            raise ValueError(f"answered {r.status_code}")
        host = (
            (urlsplit(url).hostname or url).removeprefix("www.").removeprefix("feeds.")
        )
        return parse(r.content, host)
    except Exception as exc:  # one broken feed must not hide the others
        log.info("feed %s: %s", url, exc)
        return []


def headlines(feeds: list[str], limit: int = 12) -> list[dict[str, str]]:
    """Newest from each feed in turn, so one busy feed does not fill the list."""
    if not feeds:
        return []
    with ThreadPoolExecutor(max_workers=8) as pool:
        lists = list(pool.map(_one, feeds[:20]))
    longest = max(map(len, lists), default=0)
    mixed = [items[i] for i in range(longest) for items in lists if i < len(items)]
    return mixed[:limit]
