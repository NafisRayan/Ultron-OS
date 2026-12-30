"""The web version of the Kotlin app (built by `gradlew installWeb` in `app/`)."""

from __future__ import annotations

from pathlib import Path

from fastapi.responses import FileResponse

WEB = Path(__file__).parent / "webapp"

# Windows can map .js to text/plain in its registry, and browsers then refuse the file.
TYPES = {
    ".html": "text/html",
    ".js": "text/javascript",
    ".mjs": "text/javascript",
    ".wasm": "application/wasm",
    ".css": "text/css",
    ".svg": "image/svg+xml",
    ".webmanifest": "application/manifest+json",
}

# What the Kotlin page may load. The same rules as Ultron's own (`ultron/server/middleware.py`,
# which keeps a policy that is already set), plus two hosts: the photos of the tools grid, and
# the letters and emoji that the app's own fonts do not have.
POLICY = (
    "default-src 'self' 'unsafe-inline' 'unsafe-eval'; "
    "connect-src 'self' https://images.unsplash.com https://fonts.gstatic.com; "
    "media-src 'self' blob: data:; img-src 'self' blob: data:; "
    "worker-src 'self' blob:; frame-ancestors 'self'"
)


def page(path: str, classic: Path) -> FileResponse | None:
    """The file for an address, or None when the earlier web interface should answer.

    That interface (React, in `classic`) stays at `/classic`, and answers everywhere
    while the Kotlin app has not been built."""
    path = path.strip("/")
    if path == "classic":
        file = classic / "index.html"
    else:
        file = (WEB / (path or "index.html")).resolve()
        if not file.is_relative_to(WEB.resolve()):
            return None
    if not file.is_file():
        return None
    # Names of compiled files carry a hash; the rest must be checked each time.
    fixed = file.suffix == ".wasm"
    cache = "public, max-age=31536000, immutable" if fixed else "no-cache"
    headers = {"Cache-Control": cache}
    if file.suffix == ".html" and file.is_relative_to(WEB.resolve()):
        headers["Content-Security-Policy"] = POLICY
    return FileResponse(file, media_type=TYPES.get(file.suffix), headers=headers)
