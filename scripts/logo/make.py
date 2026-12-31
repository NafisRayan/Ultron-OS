"""Draws the ULTRON OS logo and icon for every place that needs one.

    python scripts/logo/make.py        (needs Pillow)

The shape is a U that holds a dot, on a 100 x 100 sheet. The Android icon and
the app's `drawable/logo.xml` hold the same numbers, written by hand.
"""

import json
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
SHARED, PUBLIC = ROOT / "app/shared", ROOT / "frontend/public"
PINK, BLUE, DOT = (0xD4, 0x4D, 0xF0), (0x5B, 0x46, 0xF5), "#B26BFF"
U = '<path d="M20 12V50a30 30 0 0 0 60 0V12" fill="none" stroke="#fff" stroke-width="16"/>'
SMOOTH = 8


def mark(size: int, dot: str = "#fff") -> Image.Image:
    """The U and the dot. The picture ends where the shape ends."""
    big = size * SMOOTH
    s = big / 76
    out = Image.new("RGBA", (big, big), (255, 255, 255, 0))
    pen = ImageDraw.Draw(out)

    def box(x: float, y: float, r: float) -> tuple[float, ...]:
        return ((x - r) * s, (y - r) * s, (x + r) * s, (y + r) * s)

    pen.pieslice(box(38, 38, 38), 0, 180, "#fff")
    pen.pieslice(box(38, 38, 22), 0, 180, (255, 255, 255, 0))
    for x in (0, 60):
        pen.rectangle((x * s, 0, (x + 16) * s - 1, 38 * s), "#fff")
    pen.ellipse(box(38, 30, 10.5), dot)
    return out.resize((size, size), Image.Resampling.LANCZOS)


def icon(size: int, rounded: bool, part: float = 0.46) -> Image.Image:
    ramp = Image.linear_gradient("L").resize((size, size))
    slope = Image.blend(ramp, ramp.rotate(90), 0.5)  # from corner to corner
    out = Image.composite(Image.new("RGB", (size, size), BLUE), Image.new("RGB", (size, size), PINK), slope)
    inner = mark(round(size * part))
    at = (size - inner.width) // 2
    out.paste(inner, (at, at), inner)
    if rounded:
        mask = Image.new("L", (size * 4, size * 4))
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, size * 4 - 1, size * 4 - 1), size * 0.92, 255)
        out.putalpha(mask.resize((size, size), Image.Resampling.LANCZOS))
    return out


def save(picture: Image.Image, path: Path, **more: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    picture.save(path, **more)
    print(path.relative_to(ROOT).as_posix(), picture.size)


def text(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content + "\n", encoding="utf-8", newline="\n")
    print(path.relative_to(ROOT).as_posix())


SVG = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="{}">{}</svg>'
text(ROOT / "assets/logo.svg", SVG.format("12 12 76 76", U + f'<circle cx="50" cy="42" r="10.5" fill="{DOT}"/>'))
text(
    SHARED / "src/wasmJsMain/resources/icon.svg",
    SVG.format(
        "0 0 100 100",
        '<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop stop-color="#d44df0"/>'
        '<stop offset="1" stop-color="#5b46f5"/></linearGradient></defs><rect width="100" height="100" fill="url(#g)"/>'
        f'<g transform="translate(20 20) scale(.6)">{U}<circle cx="50" cy="42" r="10.5" fill="#fff"/></g>',
    ),
)
sizes = [(n, n) for n in (16, 32, 48, 64, 128, 256)]
save(icon(512, True), ROOT / "assets/icon.png")
save(mark(256, DOT), PUBLIC / "logo.png")
save(icon(180, False), PUBLIC / "apple-touch-icon.png")
save(icon(192, True), PUBLIC / "pwa-192x192.png")
save(icon(512, True), PUBLIC / "pwa-512x512.png")
small = [icon(n, True, 0.56 if n < 64 else 0.46) for n, _ in sizes]
for path in (PUBLIC / "favicon.ico", SHARED / "icons/icon.ico"):
    save(small[-1], path, sizes=sizes, append_images=small[:-1])
save(icon(1024, True), SHARED / "icons/icon.icns")
save(icon(512, True), SHARED / "icons/icon.png")
save(icon(256, True), SHARED / "src/jvmMain/composeResources/drawable/icon.png")
ios = ROOT / "app/iosApp/iosApp/Assets.xcassets"
info = {"author": "xcode", "version": 1}
save(icon(1024, False), ios / "AppIcon.appiconset/icon.png")
text(ios / "Contents.json", json.dumps({"info": info}, indent=2))
image = {"filename": "icon.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"}
text(ios / "AppIcon.appiconset/Contents.json", json.dumps({"images": [image], "info": info}, indent=2))
