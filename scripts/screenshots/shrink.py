"""Cuts the empty end off the pictures and saves them small.

    python scripts/screenshots/shrink.py FOLDER_WITH_PNG docs/screenshots
"""

import sys
from pathlib import Path

from PIL import Image, ImageChops

source, target = Path(sys.argv[1]), Path(sys.argv[2])
target.mkdir(parents=True, exist_ok=True)
for file in sorted(source.glob("*.png")):
    if file.stem.endswith("-failed"):
        continue
    picture = Image.open(file).convert("RGB")
    if file.stem.startswith(("data", "settings-")):
        plain = Image.new("RGB", picture.size, picture.getpixel((2, picture.height - 2)))
        difference = ImageChops.difference(picture, plain).convert("L").point(lambda v: 255 if v > 8 else 0)
        end = difference.getbbox()[3]
        picture = picture.crop((0, 0, picture.width, min(picture.height, end + 60)))
    width = min(picture.width, 1600)
    picture = picture.resize((width, picture.height * width // picture.width), Image.Resampling.LANCZOS)
    picture.save(target / f"{file.stem}.webp", quality=86, method=6)
