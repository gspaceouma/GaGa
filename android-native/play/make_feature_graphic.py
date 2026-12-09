#!/usr/bin/env python3
"""Render the Google Play feature graphic (1024x500) in the v4 brand.

The previous asset was a teal-to-green gradient with green chat bubbles, which
belonged to the retired identity. Play shows this banner at the top of the store
listing, so a green banner over an indigo app icon is the most visible possible
brand mismatch.

Design rules enforced here:
  * 1024x500 exactly, 24-bit RGB (Play rejects alpha on the feature graphic).
  * Every glyph and bubble stays inside the central safe area, because Play
    crops the edges on some surfaces.
  * Colours come from the same Aurora Noir tokens as the app, so regenerating
    after a brand change is a one-line edit.

Run from this directory:

    python3 make_feature_graphic.py
"""
from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).resolve().parent
OUT = HERE / "feature-graphic-1024x500.png"

W, H = 1024, 500
SS = 2  # supersample factor, downsampled at the end for clean edges

# Aurora Noir brand tokens (core/ui/theme/Color.kt).
GRADIENT = ["#5B4BE8", "#4338CA", "#2E2596"]
CHAMPAGNE = "#E7C27A"
WHITE = "#FFFFFF"
INK = "#14123C"          # shadow colour under the wordmark
DOT = "#4338CA"          # bubble dots, brand indigo

FONT_BOLD = Path("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf")
FONT_REG = Path("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")


def hex_rgb(value: str) -> tuple[int, int, int]:
    value = value.lstrip("#")
    return tuple(int(value[i : i + 2], 16) for i in (0, 2, 4))  # type: ignore[return-value]


def diagonal_gradient(size: tuple[int, int], stops: list[str]) -> Image.Image:
    """Linear gradient running from the top-left to the bottom-right."""
    w, h = size
    cols = [hex_rgb(c) for c in stops]
    img = Image.new("RGB", (w, h))
    px = img.load()
    for y in range(h):
        for x in range(w):
            t = min(max(x / w * 0.6 + y / h * 0.4, 0.0), 1.0)
            seg = t * (len(cols) - 1)
            i = min(int(seg), len(cols) - 2)
            f = seg - i
            px[x, y] = tuple(
                round(cols[i][k] + (cols[i + 1][k] - cols[i][k]) * f) for k in range(3)
            )
    return img


def bubble_with_tail(draw, box, radius, fill, tail_side="left"):
    """A speech bubble: rounded rect plus a small triangular tail."""
    x0, y0, x1, y1 = box
    draw.rounded_rectangle(box, radius=radius, fill=fill)
    tail_w = int((x1 - x0) * 0.16)
    tail_h = int((y1 - y0) * 0.20)
    if tail_side == "left":
        pts = [
            (x0 + radius * 0.6, y1 - 2),
            (x0 + radius * 0.6 + tail_w, y1 - 2),
            (x0 + radius * 0.4, y1 + tail_h),
        ]
    else:
        pts = [
            (x1 - radius * 0.6 - tail_w, y1 - 2),
            (x1 - radius * 0.6, y1 - 2),
            (x1 - radius * 0.4, y1 + tail_h),
        ]
    draw.polygon(pts, fill=fill)


def tail_side_of(box) -> str:
    """Bubbles on the right half of the canvas point their tail inward."""
    return "left" if box[0] < W * SS * 0.7 else "right"


def add_glow(canvas: Image.Image) -> Image.Image:
    """Two soft radial blobs: champagne top-right, pale indigo bottom-left."""
    w, h = canvas.size
    glow = Image.new("RGB", (w, h), (0, 0, 0))
    gdraw = ImageDraw.Draw(glow)
    gdraw.ellipse(
        (int(w * 0.62), int(-h * 0.35), int(w * 1.18), int(h * 0.55)),
        fill=(96, 74, 34),
    )
    gdraw.ellipse(
        (int(-w * 0.15), int(h * 0.45), int(w * 0.45), int(h * 1.25)),
        fill=(58, 44, 150),
    )
    glow = glow.filter(ImageFilter.GaussianBlur(70 * SS))
    # Screen-blend so the blobs lighten the gradient instead of muddying it.
    return ImageChops.screen(canvas, glow.point(lambda v: int(v * 0.75)))


def main() -> None:
    w, h = W * SS, H * SS
    canvas = diagonal_gradient((w, h), GRADIENT)
    canvas = add_glow(canvas)

    draw = ImageDraw.Draw(canvas)

    # --- Wordmark -----------------------------------------------------------
    word_font = ImageFont.truetype(str(FONT_BOLD), int(150 * SS))
    tag_font = ImageFont.truetype(str(FONT_REG), int(34 * SS))

    word = "GaGa"
    wx, wy = int(96 * SS), int(150 * SS)
    # A soft shadow keeps the white wordmark legible over the glow.
    draw.text((wx + 3 * SS, wy + 4 * SS), word, font=word_font, fill=hex_rgb(INK))
    draw.text((wx, wy), word, font=word_font, fill=WHITE)

    tagline = "Chat  \u2022  Call  \u2022  Connect"
    draw.text((wx + 4 * SS, wy + int(178 * SS)), tagline, font=tag_font, fill=hex_rgb(CHAMPAGNE))

    # --- Chat bubbles -------------------------------------------------------
    # Three bubbles, right side, staggered, all inside the safe area.
    b1 = (int(652 * SS), int(92 * SS), int(948 * SS), int(268 * SS))
    b2 = (int(586 * SS), int(292 * SS), int(800 * SS), int(402 * SS))
    b3 = (int(820 * SS), int(306 * SS), int(978 * SS), int(416 * SS))

    for box in (b1, b2, b3):
        bubble_with_tail(draw, box, int(34 * SS), WHITE, tail_side=tail_side_of(box))

    # Dots inside each bubble, in brand indigo.
    dot_r = int(13 * SS)
    dot_fill = hex_rgb(DOT)
    gap = int(44 * SS)
    for box in (b1, b2, b3):
        cx = (box[0] + box[2]) // 2
        cy = (box[1] + box[3]) // 2
        for k in (-1, 0, 1):
            x = cx + k * gap
            draw.ellipse((x - dot_r, cy - dot_r, x + dot_r, cy + dot_r), fill=dot_fill)

    canvas = canvas.resize((W, H), Image.Resampling.LANCZOS)
    canvas.convert("RGB").save(OUT, "PNG", optimize=True)
    print(f"Generated {OUT} ({W}x{H}, RGB)")


if __name__ == "__main__":
    main()
