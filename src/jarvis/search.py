"""Web search that is free, and honest when it does not work.

Order: Tavily or Brave when you gave a key, then free engines through `ddgs`,
then Wikipedia. When all of them fail this raises `SearchUnavailable`, so the
assistant says "search is down" and never "nothing exists".
"""

from __future__ import annotations

import html
import logging
import re
import threading
import time
from typing import Any
from urllib.parse import quote

import httpx

from jarvis import settings, web

log = logging.getLogger(__name__)
Result = dict[str, str]
# Best first, by a test of 3 queries each (docs/security-review.md, search part).
ENGINES = ("mojeek", "brave", "yandex", "google", "bing")
CACHE_S = 600
COOLDOWN_S = 600
WIKI_UA = "LocalAssistant/0.1 (personal desktop app) python-httpx/0.28"

_lock = threading.Lock()
_cache: dict[str, tuple[float, list[Result]]] = {}
_blocked: dict[str, float] = {}


class SearchUnavailable(RuntimeError):
    pass


def clear() -> None:
    _cache.clear()
    _blocked.clear()


def strip_tags(text: str) -> str:
    return " ".join(html.unescape(re.sub(r"<[^>]*>", " ", text)).split())


_LEAD = re.compile(
    r"^(?:please|can you|could you|tell me about|look up|search (?:the web )?(?:for|online)"
    r"|find|who (?:is|are|was|were)|what (?:is|are|was|were)|where is|when (?:is|was|did)"
    r"|why is|how (?:is|does|do|did))\s+",
    re.I,
)
_STOP = set(
    "a an the of in on at to for from by with and or is are was were be do does did "
    "how what who when where why which".split()
)


def keywords(query: str) -> str:
    """ "who is Ada Lovelace?" becomes "Ada Lovelace"."""
    text = " ".join(query.split()).rstrip("?!.")
    while (shorter := _LEAD.sub("", text)) != text:
        text = shorter
    return text.strip() or query.strip()


def relevant(hit: Result, query: str) -> bool:
    """Engines answer programs they distrust with unrelated pages. A real hit
    has more than half of the query's words, or all of them run together."""
    if re.search(r"[\u0e00-\u0e7f\u3040-\u30ff\u3400-\u9fff]", query):
        return True  # no spaces between words, so nothing to count
    words = set(re.findall(r"\w+", query.lower()))
    wanted = (words - _STOP) or words
    if not wanted:
        return True
    text = f"{hit['title']} {hit['description']} {hit['url']}".lower()
    have = set(re.findall(r"\w+", text))
    hits = sum(w in have or (len(w) > 3 and w in text) for w in wanted)
    joined = "".join(w for w in re.findall(r"\w+", query.lower()) if w in wanted)
    return hits > len(wanted) / 2 or (len(wanted) > 1 and joined in text)


def _tavily(query: str, key: str, limit: int) -> list[Result]:
    r = httpx.post(
        "https://api.tavily.com/search",
        headers={"Authorization": f"Bearer {key}"},
        json={"query": query, "max_results": limit, "search_depth": "basic"},
        timeout=12,
    )
    r.raise_for_status()
    return [
        _hit(x.get("title"), x.get("url"), (x.get("content") or "")[:400])
        for x in r.json().get("results", [])
    ]


def _brave(query: str, key: str, limit: int) -> list[Result]:
    r = httpx.get(
        "https://api.search.brave.com/res/v1/web/search",
        headers={"X-Subscription-Token": key, "Accept": "application/json"},
        params={"q": query, "count": limit},
        timeout=12,
    )
    r.raise_for_status()
    found = (r.json().get("web") or {}).get("results", [])
    return [_hit(x.get("title"), x.get("url"), x.get("description")) for x in found]


def _free(engine: str, query: str, limit: int) -> list[Result]:
    from ddgs import DDGS

    found = DDGS(timeout=8).text(query, max_results=limit, backend=engine)
    return [_hit(x.get("title"), x.get("href"), x.get("body")) for x in found]


def _wikipedia(query: str, limit: int) -> list[Result]:
    r = httpx.get(
        "https://en.wikipedia.org/w/api.php",
        headers={"User-Agent": WIKI_UA},
        params={
            "action": "query",
            "list": "search",
            "format": "json",
            "srsearch": query,
            "srlimit": limit,
        },
        timeout=10,
    )
    r.raise_for_status()
    return [
        _hit(
            f"{x['title']} (Wikipedia)",
            f"https://en.wikipedia.org/wiki/{quote(x['title'].replace(' ', '_'))}",
            x.get("snippet"),
        )
        for x in r.json()["query"]["search"]
    ]


def _hit(title: Any, url: Any, text: Any) -> Result:
    return {
        "title": strip_tags(str(title or "")),
        "url": str(url or ""),
        "description": strip_tags(str(text or "")),
    }


def _tidy(hits: list[Result], limit: int) -> list[Result]:
    seen: dict[str, Result] = {}
    for h in hits:
        if h["title"] and h["url"].startswith(("http://", "https://")):
            seen.setdefault(h["url"], h)
    return list(seen.values())[:limit]


def search(query: str, limit: int = 8) -> list[Result]:
    query = query.strip()
    if not query:
        raise ValueError("The search needs some words.")
    s = settings.get()
    key = f"{s['searchProvider']}:{' '.join(query.lower().split())}"
    hit = _cache.get(key)
    if hit and time.monotonic() - hit[0] < CACHE_S:
        return hit[1]

    short = keywords(query)
    keyed = {"tavily": _tavily, "brave": _brave}.get(s["searchProvider"])
    steps: list[tuple[str, Any, bool]] = []
    if keyed and s["searchApiKey"]:
        steps.append(
            (s["searchProvider"], lambda: keyed(query, s["searchApiKey"], limit), False)
        )
    steps += [(e, lambda e=e: _free(e, short, limit), True) for e in ENGINES]
    steps.append(("wikipedia", lambda: _wikipedia(short, limit), True))

    failures = []
    for name, ask, check in steps:
        if _blocked.get(name, 0) > time.monotonic():
            failures.append(f"{name} blocked us recently")
            continue
        try:
            raw = ask()
        except Exception as exc:  # each engine fails in its own way
            text = str(exc)
            if type(exc).__name__ == "DDGSException" and "No results" in text:
                continue  # answered, found nothing
            log.info("search: %s failed: %s", name, type(exc).__name__)
            if re.search(r"403|429|202|ratelimit|captcha", text, re.I):
                _blocked[name] = time.monotonic() + COOLDOWN_S
            failures.append(f"{name} did not answer")
            continue
        found = _tidy([h for h in raw if not check or relevant(h, short)], limit)
        if found:
            with _lock:
                if len(_cache) >= 100:
                    _cache.pop(next(iter(_cache)))
                _cache[key] = (time.monotonic(), found)
            return found
        if raw and name != "wikipedia":
            failures.append(f"{name} returned unrelated results")
    if not failures:
        return []
    raise SearchUnavailable(
        f"Web search is unavailable right now ({'; '.join(failures)}). This does not mean "
        "that nothing exists. Tell the user the search failed, and that a free Tavily key "
        "in Settings makes it reliable."
    )


def read_page(url: str, max_chars: int = 8000) -> str:
    r = web.fetch(url, timeout=12)
    if r.status_code != 200:
        raise ValueError(f"The page answered {r.status_code}.")
    if "text/" not in r.headers.get("content-type", ""):
        raise ValueError("That address is not a text page.")
    page = r.text
    found = re.search(r"<title[^>]*>(.*?)</title>", page, re.I | re.S)
    title = strip_tags(found[1]) if found else url
    for tag in ("script", "style", "nav", "footer", "header", "noscript"):
        page = re.sub(rf"<{tag}\b.*?</{tag}\s*>", " ", page, flags=re.I | re.S)
    return f"# {title}\n\n{strip_tags(page)[:max_chars]}"
