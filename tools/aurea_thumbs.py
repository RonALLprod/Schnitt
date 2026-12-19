#!/usr/bin/env python3
"""Turns the rendered Aurea previews into the effect library thumbnails.

The previews come from the desktop engine (the real shaders, default
parameters, the repo's test image):

  cd pc && AM_AUREA_THUMBS=1 ../gradlew test --tests app.absentmotion.pc.AureaThumbsTest
  python tools/aurea_thumbs.py

Each PNG in build/aurea-thumbs becomes shared/assets/effects/thumb/<id>.webp,
which is where EffectDefinition.thumbnail looks for every catalog effect.
"""
import pathlib
import sys

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE = ROOT / "build/aurea-thumbs"
THUMBS = ROOT / "shared/assets/effects/thumb"
SIZE = 192


def main() -> int:
    if not SOURCE.is_dir():
        print(f"no rendered previews in {SOURCE}; run the AureaThumbsTest first")
        return 1
    THUMBS.mkdir(parents=True, exist_ok=True)
    made = 0
    for png in sorted(SOURCE.glob("*.png")):
        image = Image.open(png).convert("RGB").resize((SIZE, SIZE), Image.LANCZOS)
        image.save(THUMBS / (png.stem + ".webp"), "WEBP", quality=82, method=6)
        made += 1
    print(f"aurea_thumbs: {made} thumbnails written to {THUMBS.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
