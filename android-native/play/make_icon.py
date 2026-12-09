#!/usr/bin/env python3
"""Render the official GaGa VectorDrawable as the Google Play 512px icon.

The vector master (`core/ui/.../drawable/ic_gaga_logo.xml`) paints its
background with an `aapt:attr` linear gradient rather than a flat
`android:fillColor`, so a renderer that only reads `fillColor` silently falls
back to whatever default it hardcodes. That is exactly how the Play icon stayed
on the retired #00C300 green after the app itself moved to the v4 "Aurora Noir"
indigo brand: the launcher icon was regenerated from a different path, but this
script kept painting green.

This version parses the gradient out of the vector so the store icon can never
drift from the installed app icon again.
"""
from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
VECTOR = (
    HERE.parent / "core" / "ui" / "src" / "main" / "res" / "drawable" / "ic_gaga_logo.xml"
)
OUT = HERE / "icon-512.png"
SIZE = 512
SCALE = 4
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
AAPT_NS = "{http://schemas.android.com/aapt}"

# Only used if the vector ever loses its gradient; matches GagaBrand in
# core/ui/theme/Color.kt so a fallback is still on-brand rather than green.
FALLBACK_STOPS = ["#5B4BE8", "#4338CA", "#2E2596"]


def parse_subpaths(path_data: str):
    tokens = re.findall(r"[MLZ]|-?\d+(?:\.\d+)?", path_data)
    subpaths, current, i = [], [], 0
    while i < len(tokens):
        token = tokens[i]
        if token == "M":
            if current:
                subpaths.append(current)
            current = [
                (round(float(tokens[i + 1]) * SCALE), round(float(tokens[i + 2]) * SCALE))
            ]
            i += 3
        elif token == "L":
            current.append(
                (round(float(tokens[i + 1]) * SCALE), round(float(tokens[i + 2]) * SCALE))
            )
            i += 3
        elif token == "Z":
            if current:
                subpaths.append(current)
                current = []
            i += 1
        else:
            raise ValueError(f"Unsupported vector path token: {token}")
    if current:
        subpaths.append(current)
    return subpaths


def polygon_area(points) -> float:
    return (
        abs(
            sum(
                points[i][0] * points[(i + 1) % len(points)][1]
                - points[(i + 1) % len(points)][0] * points[i][1]
                for i in range(len(points))
            )
        )
        / 2
    )


def hex_to_rgb(value: str) -> tuple[int, int, int]:
    value = value.lstrip("#")
    if len(value) == 8:  # ARGB
        value = value[2:]
    return tuple(int(value[i : i + 2], 16) for i in (0, 2, 4))  # type: ignore[return-value]


def read_gradient(root) -> list[tuple[float, tuple[int, int, int]]]:
    """Return [(position 0..1, rgb)] for the background gradient, if present."""
    for path in root.findall("path"):
        attr = path.find(AAPT_NS + "attr")
        if attr is None:
            continue
        gradient = attr.find("gradient")
        if gradient is None:
            continue
        stops: list[tuple[float, tuple[int, int, int]]] = []
        start = gradient.attrib.get(ANDROID_NS + "startColor")
        center = gradient.attrib.get(ANDROID_NS + "centerColor")
        end = gradient.attrib.get(ANDROID_NS + "endColor")
        if start:
            stops.append((0.0, hex_to_rgb(start)))
        if center:
            stops.append((0.5, hex_to_rgb(center)))
        if end:
            stops.append((1.0, hex_to_rgb(end)))
        if len(stops) >= 2:
            return stops
    return [(i / (len(FALLBACK_STOPS) - 1), hex_to_rgb(c)) for i, c in enumerate(FALLBACK_STOPS)]


def sample(stops, t: float) -> tuple[int, int, int]:
    t = min(max(t, 0.0), 1.0)
    for (p0, c0), (p1, c1) in zip(stops, stops[1:]):
        if p0 <= t <= p1:
            span = p1 - p0 or 1.0
            f = (t - p0) / span
            return tuple(round(c0[i] + (c1[i] - c0[i]) * f) for i in range(3))  # type: ignore[return-value]
    return stops[-1][1]


def main() -> None:
    root = ET.parse(VECTOR).getroot()
    stops = read_gradient(root)
    side = SIZE * SCALE

    # Diagonal gradient canvas (top-left -> bottom-right), matching the vector's
    # startX/startY = 0,0 and endX/endY = 512,512.
    canvas = Image.new("RGB", (side, side))
    pixels = canvas.load()
    for y in range(side):
        for x in range(side):
            pixels[x, y] = sample(stops, (x + y) / (2.0 * side))

    draw = ImageDraw.Draw(canvas)

    for path in root.findall("path"):
        data = path.attrib.get(ANDROID_NS + "pathData", "")
        fill = path.attrib.get(ANDROID_NS + "fillColor")
        if not fill or fill.lower() == "#00000000":
            # Gradient-backed or transparent background path: already painted.
            continue
        for points in parse_subpaths(data):
            if len(points) < 3:
                continue
            # The vector also carries four corner subpaths that cut the
            # rounded-square silhouette out of the glyph layer. The Play icon is
            # full-bleed and Play applies its own rounding mask, so painting
            # those would leave white wedges in the corners.
            xs_all = [p[0] for p in points]
            ys_all = [p[1] for p in points]
            near_left = max(xs_all) < 200 * SCALE
            near_right = min(xs_all) > 312 * SCALE
            near_top = max(ys_all) < 200 * SCALE
            near_bottom = min(ys_all) > 340 * SCALE
            if (near_left or near_right) and (near_top or near_bottom):
                continue
            # The two tiny inner counters in the GaGa 'a' glyphs are holes in the
            # even-odd VectorDrawable; this polygon renderer fills subpaths
            # independently, so punch them back to the background gradient.
            area = polygon_area(points)
            xs = [p[0] for p in points]
            ys = [p[1] for p in points]
            cx, cy = sum(xs) / len(xs), sum(ys) / len(ys)
            is_counter = (
                area < 150 * SCALE * SCALE
                and 220 * SCALE < cx < 335 * SCALE
                and 245 * SCALE < cy < 280 * SCALE
            )
            draw.polygon(points, fill=sample(stops, (cx + cy) / (2.0 * side)) if is_counter else fill)

    canvas.resize((SIZE, SIZE), Image.Resampling.LANCZOS).save(OUT, "PNG", optimize=True)
    print(f"Generated {OUT} from {VECTOR} using gradient stops {[c for _, c in stops]}")


if __name__ == "__main__":
    main()
