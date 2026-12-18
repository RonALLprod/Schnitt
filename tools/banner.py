"""Regenerate docs/schnitt-banner.png (README header banner).

Usage:  python tools/banner.py
Requires Pillow. Text is rendered at 2x and downsampled for crisp edges.
"""

from __future__ import annotations

import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
ICON = ROOT / "docs" / "schnitt-icon.png"
OUT = ROOT / "docs" / "schnitt-banner.png"

W, H = 1600, 520
S = 2  # supersampling factor

BG = (0x0B, 0x0D, 0x10)
CREAM = (0xFF, 0xF6, 0xE9)
CREAM_MUTED = (0xD8, 0xCF, 0xC1)
GREEN = (0x7E, 0xD9, 0xA0)
ORANGE = (0xFF, 0x6B, 0x4A)

FONTS = Path(r"C:\Windows\Fonts")
F_BLACK = FONTS / "seguibl.ttf"      # Segoe UI Black
F_SEMIBOLD = FONTS / "seguisb.ttf"   # Segoe UI Semibold
F_BOLD = FONTS / "segoeuib.ttf"      # Segoe UI Bold


def font(path: Path, size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(path), size * S)


def tracked(draw: ImageDraw.ImageDraw, xy, text, fnt, fill, tracking=0.0):
    """Draw text with letter spacing; returns the advance width."""
    x, y = xy
    for ch in text:
        draw.text((x, y), ch, font=fnt, fill=fill)
        x += fnt.getlength(ch) + tracking * S
    return x - xy[0] - tracking * S


def tracked_width(text, fnt, tracking=0.0) -> float:
    return sum(fnt.getlength(ch) for ch in text) + tracking * S * (len(text) - 1)


def draw_runs(draw, xy, runs, fnt, tracking):
    """runs: [(text, color), ...] on one line. Returns total width."""
    x, y = xy
    for text, color in runs:
        for ch in text:
            draw.text((x, y), ch, font=fnt, fill=color)
            x += fnt.getlength(ch) + tracking * S
        x -= tracking * S  # no trailing spacing between runs
    return x - xy[0]


def runs_width(runs, fnt, tracking):
    total = 0
    for i, (text, _) in enumerate(runs):
        total += sum(fnt.getlength(ch) for ch in text)
        total += tracking * S * len(text)
    return total - tracking * S


def glow_mask(size):
    """Soft elliptical radial falloff, drawn at design size, blurred, scaled."""
    mask = Image.new("L", (W, H), 0)
    d = ImageDraw.Draw(mask)
    cx, cy = 1140, 250
    rx, ry = 690, 430
    steps = 90
    peak = 62
    for i in range(steps, 0, -1):
        t = i / steps
        a = int(peak * (1 - t) ** 2.2)
        d.ellipse(
            [cx - rx * t, cy - ry * t, cx + rx * t, cy + ry * t],
            fill=a,
        )
    mask = mask.filter(ImageFilter.GaussianBlur(14))
    return mask.resize(size, Image.LANCZOS)


def main():
    size = (W * S, H * S)
    img = Image.new("RGB", size, BG)
    draw = ImageDraw.Draw(img)

    # Soft green radial glow.
    glow = Image.new("RGB", size, GREEN)
    img = Image.composite(glow, img, glow_mask(size))
    draw = ImageDraw.Draw(img)

    # Very subtle grid.
    grid = Image.new("RGBA", size, (0, 0, 0, 0))
    gd = ImageDraw.Draw(grid)
    step = 44 * S
    for x in range(0, size[0], step):
        alpha = 11 if (x // step) % 4 == 0 else 6
        gd.line([(x, 0), (x, size[1])], fill=(255, 255, 255, alpha), width=1)
    for y in range(0, size[1], step):
        alpha = 11 if (y // step) % 4 == 0 else 6
        gd.line([(0, y), (size[0], y)], fill=(255, 255, 255, alpha), width=1)
    img = Image.alpha_composite(img.convert("RGBA"), grid).convert("RGB")
    draw = ImageDraw.Draw(img)

    # App icon.
    icon_px = 208
    icon = Image.open(ICON).convert("RGBA")
    icon = icon.resize((icon_px * S, icon_px * S), Image.LANCZOS)
    icon_x, icon_y = 110, (H - icon_px) // 2
    img.paste(icon, (icon_x * S, icon_y * S), icon)
    draw = ImageDraw.Draw(img)

    # Text block.
    f_word = font(F_BLACK, 152)
    f_tag = font(F_SEMIBOLD, 42)
    f_caps = font(F_BOLD, 19)

    word = "SCHNITT"
    word_track = 2.0
    tag = "Cut. Animate. Render."
    tag_track = 0.5
    caps_track = 4.4
    caps_runs = [
        ("ANDROID VIDEO EDITOR", GREEN),
        ("  \u00b7  ", ORANGE),
        ("NATIVE GPU ENGINE", GREEN),
        ("  \u00b7  ", ORANGE),
        ("FREE", GREEN),
    ]

    w_word = tracked_width(word, f_word, word_track)
    w_tag = tracked_width(tag, f_tag, tag_track)
    w_caps = runs_width(caps_runs, f_caps, caps_track)

    bb_word = f_word.getbbox(word)
    bb_tag = f_tag.getbbox(tag)
    bb_caps = f_caps.getbbox("ANDROID")

    h_word = bb_word[3] - bb_word[1]
    h_tag = bb_tag[3] - bb_tag[1]
    h_caps = bb_caps[3] - bb_caps[1]

    gap_tag = 22 * S
    gap_rule = 24 * S
    rule_h = 3 * S
    gap_caps = 20 * S

    block_h = h_word + gap_tag + h_tag + gap_rule + rule_h + gap_caps + h_caps
    top = (H * S - block_h) // 2

    x = 378 * S
    y = top

    # Wordmark (bbox offset keeps the visible cap top on y).
    tracked(draw, (x, y - bb_word[1]), word, f_word, CREAM, word_track)
    y += h_word + gap_tag

    tracked(draw, (x, y - bb_tag[1]), tag, f_tag, CREAM_MUTED, tag_track)
    y += h_tag + gap_rule

    # Orange rule tying in the cat's ears and collar.
    draw.rounded_rectangle(
        [x, y, x + 104 * S, y + rule_h],
        radius=rule_h // 2,
        fill=ORANGE,
    )
    y += rule_h + gap_caps

    draw_runs(draw, (x, y - bb_caps[1]), caps_runs, f_caps, caps_track)

    out = img.resize((W, H), Image.LANCZOS)
    out.save(OUT, optimize=True)
    print(f"wrote {OUT} ({W}x{H})")


if __name__ == "__main__":
    main()
