"""Generates the themed launcher icons from the Schnitt cat mark.

Variants: vanilla, christmas, sakura, ocean (the alya portrait variant stays
in tools/gen_app_icons.py). Each one follows its theme's palette and motif.

Run: python tools/gen_cat_icons.py
Writes android/src/main/res/mipmap-*/ic_launcher_<variant>.png,
docs/schnitt-<variant>-icon.png and, for Christmas, windows/SchnittChristmas.ico.

Everything is drawn supersampled and softly blurred on purpose: the icons are
textured illustrations (frost, fur, snow), not flat vectors.
"""
from __future__ import annotations

import math
import pathlib
import random
from dataclasses import dataclass

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = pathlib.Path(__file__).resolve().parent.parent
CAT = ROOT / "docs" / "schnitt-icon.png"
RES = ROOT / "android" / "src" / "main" / "res"
WINDOWS = ROOT / "windows"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

S = 1024          # master side
W = S * 2         # working side (supersampled)
RNG = random.Random(20261225)


@dataclass
class Theme:
    bg: tuple
    halo: tuple
    halo_alpha: int
    top: tuple
    bottom: tuple
    feature: tuple
    tag: tuple
    motif: str
    hat: bool = False
    grain: float = 2.6


THEMES = {
    "christmas": Theme(
        bg=((18, 70, 52), (5, 26, 20)), halo=(96, 178, 164), halo_alpha=64,
        top=(238, 250, 255), bottom=(148, 197, 228),
        feature=(28, 48, 68), tag=(222, 48, 58), motif="snow", hat=True, grain=3.4,
    ),
    "vanilla": Theme(
        bg=((250, 246, 238), (232, 221, 202)), halo=(255, 255, 255), halo_alpha=110,
        top=(255, 251, 244), bottom=(234, 221, 202),
        feature=(32, 48, 40), tag=(255, 107, 74), motif="sparkle", grain=2.0,
    ),
    "sakura": Theme(
        bg=((255, 234, 242), (243, 176, 203)), halo=(255, 255, 255), halo_alpha=90,
        top=(255, 250, 252), bottom=(248, 205, 221),
        feature=(76, 44, 58), tag=(229, 72, 110), motif="petals", grain=1.8,
    ),
    "ocean": Theme(
        bg=((14, 52, 92), (6, 22, 42)), halo=(72, 132, 192), halo_alpha=72,
        top=(228, 246, 255), bottom=(140, 191, 228),
        feature=(20, 42, 66), tag=(57, 194, 215), motif="bubbles", grain=2.6,
    ),
}


def gradient(size, top, bottom):
    y = np.linspace(0, 1, size)[:, None, None]
    top = np.array(top, np.float32)[None, None, :]
    bottom = np.array(bottom, np.float32)[None, None, :]
    return Image.fromarray(np.repeat(top + (bottom - top) * y, size, axis=1).astype(np.uint8))


def smooth_noise(size, cell, seed):
    """Value noise: a tiny random grid upscaled and blurred."""
    rng = np.random.default_rng(seed)
    small = rng.random((max(2, size // cell), max(2, size // cell))).astype(np.float32)
    im = Image.fromarray((small * 255).astype(np.uint8)).resize((size, size), Image.BICUBIC)
    return np.asarray(im.filter(ImageFilter.GaussianBlur(cell / 3)), np.float32) / 255.0


def cat_mask(cat):
    """The cat's filled silhouette: bright pixels plus the holes inside them."""
    arr = np.asarray(cat.convert("RGB"), np.int16)
    bright = (arr.max(axis=2) > 70)
    solid = Image.fromarray((bright * 255).astype(np.uint8), "L")
    outside = ImageChops.invert(solid)
    for xy in ((0, 0), (solid.width - 1, 0), (0, solid.height - 1), (solid.width - 1, solid.height - 1)):
        ImageDraw.floodfill(outside, xy, 128)
    holes = np.asarray(outside, np.int16) == 255
    return (bright | holes)


def snowflake(d, x, y, r, angle, color, width):
    for i in range(6):
        a = angle + i * math.pi / 3
        x2, y2 = x + r * math.cos(a), y + r * math.sin(a)
        d.line([(x, y), (x2, y2)], fill=color, width=width)
        for f in (0.42, 0.68):
            bx, by = x + r * f * math.cos(a), y + r * f * math.sin(a)
            for side in (-1, 1):
                ba = a + side * math.pi / 4.6
                bl = r * 0.3 * (1.1 - f)
                d.line([(bx, by), (bx + bl * math.cos(ba), by + bl * math.sin(ba))], fill=color, width=width)
    d.ellipse([x - r * 0.07, y - r * 0.07, x + r * 0.07, y + r * 0.07], fill=color)


def sparkle(d, x, y, r, color):
    for a in (0, math.pi / 2):
        d.line([(x - r * math.cos(a), y - r * math.sin(a)), (x + r * math.cos(a), y + r * math.sin(a))], fill=color, width=max(1, int(r / 5)))
    d.ellipse([x - r * 0.16, y - r * 0.16, x + r * 0.16, y + r * 0.16], fill=color)


def santa_hat(size):
    """A soft Santa hat, drawn supersampled then blurred down. Returns RGBA."""
    H = size * 2
    layer = Image.new("RGBA", (H, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer, "RGBA")
    k = H / 1024.0
    def pt(x, y):
        return (x * k, y * k)

    # Spine from the brim centre up over the forehead to the floppy tip.
    base = [pt(390, 300), pt(450, 160), pt(560, 115), pt(660, 155)]
    def spine(t):
        (x0, y0), (x1, y1), (x2, y2), (x3, y3) = base
        u = 1 - t
        return (u**3 * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t**3 * x3,
                u**3 * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t**3 * y3)

    def half(t):
        return (92 * (1 - t) ** 0.8 + 10) * k

    left, right = [], []
    for i in range(49):
        t = i / 48
        x, y = spine(t)
        xa, ya = spine(max(0, t - 0.012))
        xb, yb = spine(min(1, t + 0.012))
        dx, dy = xb - xa, yb - ya
        n = math.hypot(dx, dy) or 1
        nx, ny = -dy / n, dx / n
        h = half(t)
        left.append((x + nx * h, y + ny * h))
        right.append((x - nx * h, y - ny * h))
    cone = left + right[::-1]
    d.polygon(cone, fill=(205, 33, 47, 255))

    # Soft folds and an underside shadow.
    shade = Image.new("L", (H, H), 0)
    sd = ImageDraw.Draw(shade)
    for i in range(4):
        sd.line([pt(430 + i * 18, 285 - i * 28), pt(520 + i * 22, 215 - i * 30)], fill=80, width=int(20 * k))
    sd.line([pt(410, 292), pt(520, 180), pt(640, 168)], fill=60, width=int(30 * k))
    shade = shade.filter(ImageFilter.GaussianBlur(16 * k))
    dark = Image.new("RGBA", (H, H), (108, 8, 20, 255))
    dark.putalpha(ImageChops.multiply(shade, layer.getchannel("A")))
    layer = Image.alpha_composite(layer, dark)

    shine = Image.new("L", (H, H), 0)
    ImageDraw.Draw(shine).ellipse([pt(420, 130)[0], pt(420, 130)[1], pt(560, 235)[0], pt(560, 235)[1]], fill=110)
    shine = shine.filter(ImageFilter.GaussianBlur(26 * k))
    glow = Image.new("RGBA", (H, H), (255, 160, 160, 255))
    glow.putalpha(ImageChops.multiply(shine, layer.getchannel("A")))
    layer = Image.alpha_composite(layer, glow)

    # Fluffy fur trim along the brim.
    trim = Image.new("RGBA", (H, H), (0, 0, 0, 0))
    td = ImageDraw.Draw(trim)
    p0, p1 = pt(300, 330), pt(542, 298)
    for i in range(76):
        t = i / 75
        x = p0[0] + (p1[0] - p0[0]) * t + RNG.uniform(-5, 5) * k
        y = p0[1] + (p1[1] - p0[1]) * t + RNG.uniform(-6, 8) * k
        r = RNG.uniform(20, 34) * k
        c = int(240 + RNG.uniform(-16, 8))
        td.ellipse([x - r, y - r, x + r, y + r], fill=(c, min(255, c + 5), 255, 255))
    trim = trim.filter(ImageFilter.GaussianBlur(3 * k))
    layer = Image.alpha_composite(layer, trim)

    # Pompom at the tip.
    tip = spine(1.0)
    pom = Image.new("RGBA", (H, H), (0, 0, 0, 0))
    pd = ImageDraw.Draw(pom)
    for _ in range(52):
        a = RNG.uniform(0, math.tau)
        rr = RNG.uniform(0, 28) * k
        x, y = tip[0] + rr * math.cos(a), tip[1] + rr * math.sin(a)
        r = RNG.uniform(10, 19) * k
        c = int(242 + RNG.uniform(-14, 8))
        pd.ellipse([x - r, y - r, x + r, y + r], fill=(c, c + 4, 255, 255))
    pom = pom.filter(ImageFilter.GaussianBlur(4 * k))
    layer = Image.alpha_composite(layer, pom)

    layer = layer.filter(ImageFilter.GaussianBlur(1.1 * k))
    return layer.resize((size, size), Image.LANCZOS)


def frozen_cat(cat, size, theme: Theme):
    """The cat recoloured as ice: cool gradient, frost mottle, rim light,
    cracked-ice lines and soft edges, with its face kept readable."""
    src = cat.convert("RGBA").resize((size, size), Image.LANCZOS)
    mask = cat_mask(cat)
    mask_img = Image.fromarray((mask * 255).astype(np.uint8), "L").resize((size, size), Image.LANCZOS)

    ys = np.linspace(0, 1, size)[:, None]
    top = np.array(theme.top, np.float32)
    bottom = np.array(theme.bottom, np.float32)
    fill = top[None, :] + (bottom - top)[None, :] * ys
    fill = np.repeat(fill[:, None, :], size, axis=1)
    mottle = smooth_noise(size, size // 18, 3) - 0.5
    fill += (mottle * 10)[:, :, None]
    frost = smooth_noise(size, size // 50, 5)
    fill += ((frost > 0.8) * 10)[:, :, None]
    fill_img = Image.fromarray(np.clip(fill, 0, 255).astype(np.uint8)).convert("RGBA")

    # Rim shading: darker at the edge, white light from the upper left.
    soft = mask_img.filter(ImageFilter.GaussianBlur(size / 90))
    inner = ImageChops.subtract(mask_img, soft.point(lambda v: max(0, v - 40)))
    shadow = Image.new("RGBA", (size, size), (40, 86, 132, 105))
    shadow.putalpha(ImageChops.multiply(inner, mask_img))
    lit = Image.new("L", (size, size), 0)
    ImageDraw.Draw(lit).ellipse([-size * 0.3, -size * 0.5, size * 0.8, size * 0.4], fill=165)
    lit = lit.filter(ImageFilter.GaussianBlur(size / 25))
    rim = Image.new("RGBA", (size, size), (255, 255, 255, 255))
    rim.putalpha(ImageChops.multiply(lit, inner))

    body = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    body.paste(fill_img, (0, 0), mask_img)
    body = Image.alpha_composite(body, Image.composite(shadow, Image.new("RGBA", (size, size), (0, 0, 0, 0)), inner))
    body = Image.alpha_composite(body, Image.composite(rim, Image.new("RGBA", (size, size), (0, 0, 0, 0)), inner))

    # Thin ice cracks, faint and soft.
    cracks = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    cd = ImageDraw.Draw(cracks)
    for _ in range(6):
        x, y = RNG.uniform(0.3, 0.7) * size, RNG.uniform(0.3, 0.65) * size
        pts = [(x, y)]
        for _ in range(RNG.randint(3, 5)):
            x += RNG.uniform(-60, 60) * size / 1024
            y += RNG.uniform(-40, 40) * size / 1024
            pts.append((x, y))
        cd.line(pts, fill=(255, 255, 255, 60), width=max(1, size // 800), joint="curve")
    cracks = cracks.filter(ImageFilter.GaussianBlur(size / 900))
    body = Image.alpha_composite(body, Image.composite(cracks, Image.new("RGBA", (size, size), (0, 0, 0, 0)), mask_img))

    # The collar tag stays an ornament: a glossy rounded tag with a small bell.
    # ImageDraw replaces RGBA pixels instead of blending, so every shade here is
    # a solid colour and soft shadows go through their own composited layer.
    arr = np.asarray(src.convert("RGB"), np.int16)
    r, g, b = arr[..., 0], arr[..., 1], arr[..., 2]
    tag = (r > 170) & (g > 30) & (g < 175) & (b < 150)
    tag[: int(size * 0.62)] = False
    rows = np.where(tag.any(axis=1))[0]
    cols = np.where(tag.any(axis=0))[0]
    no_tag_mask = np.ones((size, size), bool)
    if len(rows) and len(cols):
        pad = size // 120
        x0, x1 = cols.min() - pad, cols.max() + pad
        y0, y1 = rows.min() - pad, rows.max() + pad
        radius = int(min(x1 - x0, y1 - y0) * 0.34)
        tag_layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        td = ImageDraw.Draw(tag_layer)
        td.rounded_rectangle([x0, y0, x1, y1], radius, fill=theme.tag + (255,))
        dark = tuple(int(c * 0.78) for c in theme.tag)
        light = tuple(min(255, int(c + (255 - c) * 0.38)) for c in theme.tag)
        td.rounded_rectangle([x0, (y0 + y1) // 2, x1, y1], radius, fill=dark + (255,))
        td.rounded_rectangle([x0 + pad, y0 + pad, x1 - pad, (y0 + y1) // 2 - pad], radius, fill=light + (255,))
        cx, cy = (x0 + x1) // 2, (y0 + y1) // 2
        bell = float(x1 - x0) * 0.17
        shadow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        ImageDraw.Draw(shadow).ellipse([cx - bell * 1.3, cy - bell * 1.1, cx + bell * 1.3, cy + bell * 1.5], fill=(0, 0, 0, 110))
        shadow = shadow.filter(ImageFilter.GaussianBlur(bell * 0.35))
        td.ellipse([cx - bell, cy - bell, cx + bell, cy + bell], fill=(255, 244, 220, 255))
        td.ellipse([cx - bell * 0.5, cy - bell * 0.6, cx, cy - bell * 0.05], fill=(255, 255, 255, 255))
        tag_layer = Image.alpha_composite(tag_layer, shadow)
        tag_layer = tag_layer.filter(ImageFilter.GaussianBlur(size / 1800))
        body = Image.alpha_composite(body, tag_layer)
        # Keep the old tag's dark centre from being redrawn as a face feature.
        excluded = Image.new("L", (size, size), 0)
        ImageDraw.Draw(excluded).rounded_rectangle([x0, y0, x1, y1], radius, fill=255)
        no_tag_mask = np.asarray(excluded) < 40

    # Keep the face: the dark eyes and mouth from the original, tinted.
    dark = (arr.max(axis=2) < 90)
    eroded = mask_img.filter(ImageFilter.MinFilter(max(3, (size // 256) * 2 + 1)))
    kept = np.asarray(eroded) > 128
    features = np.zeros((size, size, 4), np.uint8)
    features[..., 0], features[..., 1], features[..., 2] = theme.feature
    features[..., 3] = np.where(dark & kept & no_tag_mask, 235, 0).astype(np.uint8)
    face = Image.fromarray(features, "RGBA").filter(ImageFilter.GaussianBlur(size / 1400))
    body = Image.alpha_composite(body, face)

    smooth = mask_img.filter(ImageFilter.GaussianBlur(size / 900))
    body.putalpha(ImageChops.multiply(body.getchannel("A"), smooth))
    return body, mask_img


def icicles(mask_img, size):
    """A few soft icicles hanging from the chin."""
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer, "RGBA")
    m = np.asarray(mask_img)
    for _ in range(6):
        x = RNG.randint(int(size * 0.34), int(size * 0.66))
        column = np.where(m[:, x] > 128)[0]
        if len(column) == 0:
            continue
        y = column.max()
        w = RNG.uniform(5, 10) * size / 1024
        length = RNG.uniform(26, 66) * size / 1024
        shade = RNG.randint(195, 232)
        d.polygon([(x - w, y - 8), (x + w, y - 8), (x, y + length)], fill=(shade, shade + 14, 255, 210))
        d.line([(x - w * 0.25, y), (x - w * 0.08, y + length * 0.72)], fill=(255, 255, 255, 210), width=max(1, int(size / 700)))
    return layer.filter(ImageFilter.GaussianBlur(size / 1000))


def snow_layers(size):
    """Depth-layered snow: blurred bokeh behind, detailed flakes in front."""
    back = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(back, "RGBA")
    for _ in range(26):
        x, y = RNG.uniform(0, size), RNG.uniform(0, size)
        r = RNG.uniform(8, 34) * size / 1024
        d.ellipse([x - r, y - r, x + r, y + r], fill=(235, 245, 255, RNG.randint(28, 62)))
    back = back.filter(ImageFilter.GaussianBlur(size / 60))

    mid = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(mid, "RGBA")
    for _ in range(70):
        x, y = RNG.uniform(0, size), RNG.uniform(0, size)
        r = RNG.uniform(1.5, 6) * size / 1024
        d.ellipse([x - r, y - r, x + r, y + r], fill=(255, 255, 255, RNG.randint(130, 220)))
    mid = mid.filter(ImageFilter.GaussianBlur(size / 800))

    front = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(front, "RGBA")
    for _ in range(22):
        x, y = RNG.uniform(size * 0.05, size * 0.95), RNG.uniform(size * 0.05, size * 0.95)
        r = RNG.uniform(14, 38) * size / 1024
        w = max(1, int(size / 430))
        glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        snowflake(ImageDraw.Draw(glow, "RGBA"), x, y, r, RNG.uniform(0, math.tau), (210, 235, 255, 110), w * 3)
        front = Image.alpha_composite(front, glow.filter(ImageFilter.GaussianBlur(size / 300)))
        snowflake(d, x, y, r, RNG.uniform(0, math.tau), (255, 255, 255, RNG.randint(185, 245)), w)
    front = front.filter(ImageFilter.GaussianBlur(size / 1600))
    return back, mid, front


def petals(size):
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer, "RGBA")
    for _ in range(26):
        x, y = RNG.uniform(0, size), RNG.uniform(0, size)
        r = RNG.uniform(5, 14) * size / 1024
        turn = RNG.uniform(0, 360)
        colour = (255, RNG.randint(150, 205), RNG.randint(185, 220), RNG.randint(120, 210))
        petal = Image.new("RGBA", (int(r * 4), int(r * 4)), (0, 0, 0, 0))
        pd = ImageDraw.Draw(petal)
        pd.chord([0, 0, r * 4 - 1, r * 2.6], 195, 345, fill=colour)
        petal = petal.rotate(turn, expand=True, resample=Image.BICUBIC)
        layer.alpha_composite(petal, (int(x), int(y)))
    blurred = layer.filter(ImageFilter.GaussianBlur(size / 90))
    return Image.alpha_composite(blurred, layer)


def bubbles(size):
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer, "RGBA")
    for _ in range(24):
        x, y = RNG.uniform(0, size), RNG.uniform(0, size)
        r = RNG.uniform(4, 20) * size / 1024
        a = RNG.randint(50, 130)
        d.ellipse([x - r, y - r, x + r, y + r], outline=(210, 235, 255, a), width=max(1, int(size / 600)))
        d.ellipse([x - r * 0.45, y - r * 0.55, x - r * 0.05, y - r * 0.2], fill=(255, 255, 255, a + 50))
    return layer.filter(ImageFilter.GaussianBlur(size / 700))


def sparkles(size):
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer, "RGBA")
    for _ in range(18):
        x, y = RNG.uniform(0, size), RNG.uniform(0, size)
        r = RNG.uniform(6, 20) * size / 1024
        sparkle(d, x, y, r, (255, 255, 255, RNG.randint(120, 210)))
    for _ in range(40):
        x, y = RNG.uniform(0, size), RNG.uniform(0, size)
        r = RNG.uniform(1, 4) * size / 1024
        d.ellipse([x - r, y - r, x + r, y + r], fill=(255, 255, 255, RNG.randint(90, 180)))
    return layer.filter(ImageFilter.GaussianBlur(size / 900))


def squircle_mask(size, radius_frac=0.24):
    mask = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(mask)
    r = int(size * radius_frac)
    d.rounded_rectangle([0, 0, size - 1, size - 1], r, fill=255)
    return mask


def build(variant: str):
    theme = THEMES[variant]
    cat = Image.open(CAT).convert("RGBA")
    size = W
    bg = gradient(size, *theme.bg).convert("RGBA")

    grain = np.asarray(bg, np.float32)
    noise = np.random.default_rng(7).normal(0, theme.grain, (size, size, 1))
    grain[..., :3] = np.clip(grain[..., :3] + noise, 0, 255)
    bg = Image.fromarray(grain.astype(np.uint8), "RGBA")

    halo = Image.new("L", (size, size), 0)
    ImageDraw.Draw(halo).ellipse([size * 0.14, size * 0.10, size * 0.86, size * 0.82], fill=theme.halo_alpha)
    halo = halo.filter(ImageFilter.GaussianBlur(size / 12))
    bg = Image.composite(Image.new("RGBA", (size, size), theme.halo + (255,)), bg, halo)

    back = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    mid = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    front = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    if theme.motif == "snow":
        back, mid, front = snow_layers(size)
    elif theme.motif == "petals":
        mid = petals(size)
    elif theme.motif == "bubbles":
        mid = bubbles(size)
    elif theme.motif == "sparkle":
        mid = sparkles(size)

    out = Image.alpha_composite(bg, back)
    body, mask_img = frozen_cat(cat, size, theme)
    out = Image.alpha_composite(out, body)
    if theme.hat:
        out = Image.alpha_composite(out, icicles(mask_img, size))
        out = Image.alpha_composite(out, santa_hat(size))
    out = Image.alpha_composite(out, mid)
    out = Image.alpha_composite(out, front)

    vig = Image.new("L", (size, size), 0)
    ImageDraw.Draw(vig).ellipse([-size * 0.25, -size * 0.25, size * 1.25, size * 1.25], fill=255)
    vig = vig.filter(ImageFilter.GaussianBlur(size / 8))
    out = Image.composite(out, Image.new("RGBA", (size, size), (0, 8, 6, 255)), vig)

    out = out.resize((S, S), Image.LANCZOS)
    rounded = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    rounded.paste(out, (0, 0), squircle_mask(S))
    return rounded


def main():
    for variant in THEMES:
        master = build(variant)
        master.save(ROOT / "docs" / f"schnitt-{variant}-icon.png")
        for density, px in DENSITIES.items():
            folder = RES / f"mipmap-{density}"
            folder.mkdir(parents=True, exist_ok=True)
            master.resize((px, px), Image.LANCZOS).save(folder / f"ic_launcher_{variant}.png")
        if variant == "christmas":
            WINDOWS.mkdir(exist_ok=True)
            master.save(WINDOWS / "SchnittChristmas.ico", sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
        print("variant", variant)
    print("done")


if __name__ == "__main__":
    main()
