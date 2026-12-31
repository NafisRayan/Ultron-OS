"""Images, video clips and short films."""

from __future__ import annotations

import base64
import colorsys
import json
import logging
import math
import re
import time
import uuid
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor
from html import escape
from pathlib import Path
from typing import Any

import httpx

from jarvis import config, db, llm, providers, settings, web

log = logging.getLogger(__name__)

STYLES = {
    "photo": "photorealistic, natural lighting, sharp focus, high detail",
    "cinematic": "cinematic still, dramatic lighting, shallow depth of field, film grain, wide aspect",
    "anime": "anime style, clean line art, vibrant cel shading",
    "watercolor": "watercolor painting, soft washes, textured paper",
    "pixel": "pixel art, 16-bit, limited palette, crisp pixels",
    "line-art": "minimal black ink line art, white background",
    "3d-render": "3D render, octane, soft global illumination, studio backdrop",
    "sketch": "pencil sketch, graphite shading, hand-drawn",
}
_BLOCKED = re.compile(
    r"\b(child porn|cp|underage|minor nude|nude child(ren)?|loli(con)?|shota|bestiality"
    r"|rape|gore|behead(ing)?|dismember\w*)\b",
    re.I,
)
IMAGE_TYPES = {"image/png", "image/jpeg", "image/webp", "image/gif", "image/svg+xml"}


# --- images -----------------------------------------------------------------------


def _random(seed: str) -> Callable[[], float]:
    """xorshift from a text hash: the same prompt always gives the same art."""
    mask = 0xFFFFFFFF
    h = (1779033703 ^ len(seed)) & mask
    for ch in seed:
        h = ((h ^ ord(ch)) * 3432918353) & mask
        h = ((h << 13) | (h >> 19)) & mask
    state = h or 1

    def step() -> float:
        nonlocal state
        state ^= (state << 13) & mask
        state ^= state >> 17
        state ^= (state << 5) & mask
        return state / 4294967296

    return step


def _hex(hue: int, saturation: int, light: int) -> str:
    """The app draws with Skia, which shows hsl() colours as black."""
    rgb = colorsys.hls_to_rgb(hue / 360, light / 100, saturation / 100)
    return "#" + "".join(f"{round(c * 255):02x}" for c in rgb)


def draw(prompt: str, size: int = 512) -> str:
    """Abstract SVG art made from the words themselves. Free, offline, no model."""
    rand = _random(prompt.lower().strip() or "jarvis")
    hue = int(rand() * 360)
    hue2 = (hue + 40 + int(rand() * 80)) % 360
    palette = [
        _hex((hue + i * 25) % 360, 55 + int(rand() * 35), 45 + int(rand() * 30))
        for i in range(5)
    ]

    def color() -> str:
        return palette[int(rand() * 5)]

    shapes = []
    for _ in range(3 + int(rand() * 5)):
        shapes.append(
            f'<circle cx="{rand() * size:.1f}" cy="{rand() * size:.1f}" r="{10 + rand() * 60:.1f}"'
            f' fill="{color()}" opacity="{0.18 + rand() * 0.35:.2f}" filter="url(#blur)"/>'
        )
    for _ in range(24 + int(rand() * 26)):
        x, y, angle = rand() * size, rand() * size, rand() * math.tau
        points = [f"M {x:.1f} {y:.1f}"]
        for _ in range(30 + int(rand() * 40)):
            angle += (rand() - 0.5) * 0.9
            x += math.cos(angle) * 9
            y += math.sin(angle) * 9
            points.append(f"L {x:.1f} {y:.1f}")
        shapes.append(
            f'<path d="{" ".join(points)}" fill="none" stroke="{color()}" stroke-linecap="round"'
            f' stroke-width="{0.6 + rand() * 2.2:.2f}" stroke-opacity="{0.25 + rand() * 0.55:.2f}"/>'
        )
    body = "\n".join(shapes)
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 {size} {size}">
<defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
<stop offset="0%" stop-color="{_hex(hue, 45, 16)}"/><stop offset="100%" stop-color="{_hex(hue2, 55, 9)}"/>
</linearGradient><filter id="blur" x="-200%" y="-200%" width="500%" height="500%"><feGaussianBlur stdDeviation="{12 + rand() * 26:.1f}"/></filter></defs>
<rect width="{size}" height="{size}" fill="url(#bg)"/>
{body}
<text x="50%" y="{size - 14}" text-anchor="middle" font-family="monospace" font-size="11" fill="{_hex(hue, 30, 78)}" opacity="0.85">{escape(prompt[:60])}</text>
</svg>"""


def _image_model(prompt: str, size: str) -> tuple[str, bytes]:
    p = providers.active()
    if not p["imageModel"] or not p["baseUrl"]:
        raise ValueError(
            "No image model is set. Add one in Settings → Providers, or switch image mode to generated art."
        )
    if not re.fullmatch(r"\d{2,5}x\d{2,5}", size):
        size = "1024x1024"
    r = httpx.post(
        f"{p['baseUrl']}/images/generations",
        headers=llm._headers(p),
        json={"model": p["imageModel"], "prompt": prompt, "n": 1, "size": size},
        timeout=180,
    )
    if r.status_code != 200:
        raise llm.LLMError(llm._message(r.status_code, r.text), r.status_code)
    first = (r.json().get("data") or [{}])[0]
    if first.get("b64_json"):
        return "image/png", base64.b64decode(first["b64_json"])
    if first.get("url"):
        got = web.fetch(
            first["url"], timeout=120, max_bytes=25_000_000, strict_size=True
        )
        mime = got.headers.get("content-type", "").split(";")[0].strip().lower()
        if got.status_code != 200 or mime not in IMAGE_TYPES - {"image/svg+xml"}:
            raise ValueError("The provider returned an image that could not be read.")
        return mime, got.content
    raise ValueError("The provider returned no image.")


def _enhance(prompt: str, style: str) -> str:
    try:
        return (
            llm.generate(
                "Rewrite the user's image idea into one vivid, concrete image-generation prompt "
                "(subject, setting, composition, lighting, style). At most 120 words. Reply with ONLY the prompt.",
                f"{prompt}\nStyle: {style}" if style else prompt,
                400,
                "image-prompt",
            )
            or prompt
        )
    except Exception:  # better words are a bonus
        return prompt


def make_image(prompt: str, style: str = "", size: str = "") -> dict[str, Any]:
    s = settings.get()
    prompt = prompt.strip()
    if not prompt:
        raise ValueError("Describe the picture first.")
    if s["imageSafety"] and _BLOCKED.search(prompt):
        raise ValueError("That image request is blocked by the content safety filter.")
    model = s["imageMode"] == "model"
    final = _enhance(prompt, style) if model and s["imageEnhance"] else prompt
    if style in STYLES:
        final = f"{final}, {STYLES[style]}"
    if model:
        mime, data = _image_model(final, size)
    else:
        digits = re.match(r"\d+", size)
        pixels = min(max(int(digits[0]) if digits else 512, 128), 1024)
        mime, data = "image/svg+xml", draw(final, pixels).encode()
    new = store_image(final, s["imageMode"], mime, data)
    return image_info(db.one("SELECT * FROM jv_images WHERE id=?", new) or {})


def store_image(
    prompt: str, mode: str, mime: str, data: bytes, created: float | None = None
) -> int:
    return db.insert(
        "jv_images",
        prompt=prompt,
        mode=mode,
        mime=mime,
        data=data,
        created=created or db.now(),
    )


def image_info(r: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": r["id"],
        "prompt": r["prompt"],
        "mode": r["mode"],
        "mime": r["mime"],
        "url": f"/api/images/{r['id']}",
        "createdAt": db.iso(r["created"]),
    }


def images(page: int, per_page: int = 24) -> dict[str, Any]:
    found = db.rows(
        "SELECT id, prompt, mode, mime, created FROM jv_images ORDER BY id DESC LIMIT ? OFFSET ?",
        per_page + 1,
        page * per_page,
    )
    return {
        "images": [image_info(r) for r in found[:per_page]],
        "hasMore": len(found) > per_page,
        "page": page,
    }


# --- video ------------------------------------------------------------------------

POLL_S = 5.0
WAIT_S = 300.0


class StillRunning(RuntimeError):
    pass


def _video_provider(provider_id: int | None = None) -> dict[str, Any]:
    p = (providers.find(provider_id) if provider_id else None) or providers.active()
    if not p["videoModel"] or not p["baseUrl"]:
        raise ValueError(
            "Video generation is not set up. It needs a provider with a video model; "
            "no free provider offers one today, so this feature is optional."
        )
    return p


def _job(p: dict[str, Any], job_id: str) -> dict[str, Any]:
    r = httpx.get(
        f"{p['baseUrl']}/videos/{job_id}", headers=llm._headers(p), timeout=30
    )
    if r.status_code != 200:
        raise llm.LLMError(llm._message(r.status_code, r.text), r.status_code)
    return r.json()


def _job_error(job: dict[str, Any]) -> str:
    err = job.get("error") or "unknown error"
    return str(err.get("message") or err.get("code") if isinstance(err, dict) else err)


def _save_video(
    p: dict[str, Any], job_id: str, prompt: str, model: str, seconds: str
) -> dict[str, Any]:
    r = httpx.get(
        f"{p['baseUrl']}/videos/{job_id}/content",
        headers=llm._headers(p),
        timeout=300,
        follow_redirects=True,
    )
    if r.status_code != 200 or not r.content:
        raise llm.LLMError(f"Video download failed ({r.status_code})", r.status_code)
    webm = r.headers.get("content-type", "").startswith("video/webm")
    file = config.sub_dir("videos") / f"{uuid.uuid4().hex}.{'webm' if webm else 'mp4'}"
    file.write_bytes(r.content)
    new = db.insert(
        "jv_videos",
        prompt=prompt,
        model=model,
        seconds=seconds,
        mime="video/webm" if webm else "video/mp4",
        file=file.name,
        created=db.now(),
    )
    return {
        "id": new,
        "videoUrl": f"/api/videos/{new}",
        "seconds": seconds,
        "model": model,
    }


def make_video(prompt: str, seconds: str = "4", size: str = "") -> dict[str, Any]:
    if size and not re.fullmatch(r"\d{2,5}x\d{2,5}", size):
        raise ValueError(f'Invalid size "{size}". Use WIDTHxHEIGHT, e.g. 1280x720.')
    p = _video_provider()
    body = {"model": p["videoModel"], "prompt": prompt, "seconds": seconds}
    if size:
        body["size"] = size
    r = httpx.post(
        f"{p['baseUrl']}/videos", headers=llm._headers(p), json=body, timeout=60
    )
    if r.status_code not in (200, 201, 202):
        raise llm.LLMError(llm._message(r.status_code, r.text), r.status_code)
    job = r.json()
    job_id = str(job.get("id") or "")
    if not job_id:
        raise ValueError("The provider returned no video job.")
    # Written down first: a job already paid for survives a crash or a timeout.
    parked = db.insert(
        "jv_video_jobs",
        job_id=job_id,
        prompt=prompt,
        model=p["videoModel"],
        seconds=seconds,
        provider_id=p["id"],
        created=db.now(),
    )
    stop = time.monotonic() + WAIT_S
    misses = 0
    while job.get("status") not in ("completed", "failed"):
        if time.monotonic() > stop:
            raise StillRunning(
                "The video is still running at the provider. Ask me to check it in a minute or two."
            )
        time.sleep(POLL_S)
        try:
            job, misses = _job(p, job_id), 0
        except (httpx.HTTPError, llm.LLMError):
            misses += 1
            if misses >= 5:
                raise StillRunning(
                    "The provider stopped answering. The video is kept; ask me to check it later."
                ) from None
    if job["status"] == "failed":
        db.delete("jv_video_jobs", parked)
        raise ValueError(f"Video generation failed: {_job_error(job)}")
    made = _save_video(p, job_id, prompt, p["videoModel"], seconds)
    db.delete("jv_video_jobs", parked)
    return made


def check_videos() -> dict[str, Any]:
    done, failed, running = [], [], 0
    for r in db.rows("SELECT * FROM jv_video_jobs ORDER BY id DESC LIMIT 5"):
        try:
            p = _video_provider(r["provider_id"])
            job = _job(p, r["job_id"])
            if job.get("status") == "completed":
                # Claim it, so two checks at once cannot store it twice.
                if db.delete("jv_video_jobs", r["id"]):
                    try:
                        made = _save_video(
                            p, r["job_id"], r["prompt"], r["model"], r["seconds"]
                        )
                    except Exception:
                        db.insert(
                            "jv_video_jobs", **{k: v for k, v in r.items() if k != "id"}
                        )
                        raise
                    done.append({"prompt": r["prompt"], "videoUrl": made["videoUrl"]})
            elif job.get("status") == "failed":
                failed.append({"prompt": r["prompt"], "error": _job_error(job)})
                db.delete("jv_video_jobs", r["id"])
            else:
                running += 1
        except llm.LLMError as exc:
            if 400 <= exc.status < 500 and exc.status != 429:  # the provider lost it
                failed.append({"prompt": r["prompt"], "error": str(exc)})
                db.delete("jv_video_jobs", r["id"])
            else:
                running += 1
        except httpx.HTTPError:
            running += 1
    return {"completed": done, "failed": failed, "stillRunning": running}


def video_file(video_id: int) -> tuple[Path, str] | None:
    r = db.one("SELECT file, mime FROM jv_videos WHERE id=?", video_id)
    if not r:
        return None
    path = config.sub_dir("videos") / Path(r["file"]).name
    return (path, r["mime"]) if path.is_file() else None


# --- films ------------------------------------------------------------------------

_pool = ThreadPoolExecutor(max_workers=2, thread_name_prefix="jarvis-film")


def parse_storyboard(text: str, wanted: int) -> list[dict[str, Any]]:
    found = re.search(r"\[.*\]", text, re.S)
    try:
        raw = json.loads(found[0] if found else text)
    except ValueError:
        lines = [
            re.sub(r"^\s*(?:[-*]|\d+[.)])\s*", "", x).strip() for x in text.splitlines()
        ]
        raw = [x for x in lines if len(x) > 8]
    scenes = []
    for item in raw if isinstance(raw, list) else []:
        item = {"prompt": item} if isinstance(item, str) else item
        prompt = (
            str(item.get("prompt") or "").strip()[:1000]
            if isinstance(item, dict)
            else ""
        )
        if prompt:
            length = item.get("durationSec")
            scenes.append(
                {"prompt": prompt, "durationSec": length if length in (8, 12) else 4}
            )
    return scenes[: min(6, max(2, wanted))]


def make_film(idea: str, scenes: int = 3) -> dict[str, Any]:
    _video_provider()  # fail before writing a storyboard nobody can film
    count = min(6, max(2, scenes))
    text = llm.generate(
        f"You are a film director. Write a storyboard of exactly {count} scenes for a short film. "
        'Reply with ONLY a JSON array: [{"prompt": "<vivid visual description incl. camera, lighting, motion>",'
        ' "durationSec": 4}]. Keep characters and style consistent across scenes.',
        idea,
        1500,
        "film",
    )
    board = parse_storyboard(text, count)
    if len(board) < 2:
        raise ValueError("Could not write a storyboard. Try a more specific idea.")
    film = db.insert(
        "jv_films",
        title=idea[:200],
        scenes=json.dumps(board),
        status="pending",
        created=db.now(),
    )
    _pool.submit(_render, film)
    return {
        "filmUrl": f"/api/films/{film}",
        "scenes": [s["prompt"] for s in board],
        "note": "Clips are made in the background, 1 to 5 minutes each.",
    }


def _render(film_id: int) -> None:
    r = db.one("SELECT scenes FROM jv_films WHERE id=?", film_id)
    scenes = json.loads(r["scenes"]) if r else []

    def clip(scene: dict[str, Any]) -> dict[str, Any]:
        try:
            made = make_video(scene["prompt"], str(scene["durationSec"]))
            return {**scene, "videoId": made["id"]}
        except StillRunning:
            return scene
        except Exception as exc:
            log.warning("film %s: a scene failed: %s", film_id, exc)
            return {**scene, "error": str(exc)[:300]}

    with ThreadPoolExecutor(max_workers=3) as pool:
        scenes = list(pool.map(clip, scenes))
    db.update(
        "jv_films", film_id, scenes=json.dumps(scenes), status=_film_status(scenes)
    )


def _film_status(scenes: list[dict[str, Any]]) -> str:
    done = sum("videoId" in s for s in scenes)
    if done == len(scenes):
        return "done"
    if done:
        return "partial"
    return "failed" if all("error" in s for s in scenes) else "pending"


def films() -> list[dict[str, Any]]:
    found = db.rows("SELECT id FROM jv_films ORDER BY id DESC LIMIT 50")
    return [f for r in found if (f := film(r["id"]))]


def film(film_id: int) -> dict[str, Any] | None:
    r = db.one("SELECT * FROM jv_films WHERE id=?", film_id)
    if not r:
        return None
    scenes = json.loads(r["scenes"])
    changed = False
    for s in scenes:  # a clip that finished later joins by its exact prompt
        if "videoId" not in s and "error" not in s:
            late = db.one(
                "SELECT id FROM jv_videos WHERE prompt=? ORDER BY id DESC", s["prompt"]
            )
            if late:
                s["videoId"], changed = late["id"], True
    status = _film_status(scenes)
    if changed:
        db.update("jv_films", film_id, scenes=json.dumps(scenes), status=status)
    return {
        "id": r["id"],
        "title": r["title"],
        "scenes": scenes,
        "status": status,
        "createdAt": db.iso(r["created"]),
        "clips": [f"/api/videos/{s['videoId']}" for s in scenes if "videoId" in s],
    }
