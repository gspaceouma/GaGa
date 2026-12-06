#!/usr/bin/env python3
"""Render the official GaGa Android VectorDrawable as the Google Play 512px icon."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
VECTOR = HERE.parent / "core" / "ui" / "src" / "main" / "res" / "drawable" / "ic_gaga_logo.xml"
OUT = HERE / "icon-512.png"
SIZE = 512
SCALE = 4
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


def parse_subpaths(path_data: str):
    tokens = re.findall(r"[MLZ]|-?\d+(?:\.\d+)?", path_data)
    subpaths, current, i = [], [], 0
    while i < len(tokens):
        token = tokens[i]
        if token == "M":
            if current:
                subpaths.append(current)
            current = [(round(float(tokens[i + 1]) * SCALE), round(float(tokens[i + 2]) * SCALE))]
            i += 3
        elif token == "L":
            current.append((round(float(tokens[i + 1]) * SCALE), round(float(tokens[i + 2]) * SCALE)))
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


def polygon_area(points):
    return abs(sum(
        points[i][0] * points[(i + 1) % len(points)][1]
        - points[(i + 1) % len(points)][0] * points[i][1]
        for i in range(len(points))
    )) / 2


def main():
    root = ET.parse(VECTOR).getroot()
    canvas = Image.new("RGB", (SIZE * SCALE, SIZE * SCALE), "#00C300")
    draw = ImageDraw.Draw(canvas)

    for path in root.findall(ANDROID_NS + "path"):
        data = path.attrib.get(ANDROID_NS + "pathData", "")
        fill = path.attrib.get(ANDROID_NS + "fillColor", "#00C300")
        for points in parse_subpaths(data):
            if len(points) < 3 or fill.lower() == "#00000000":
                continue
            # The two tiny inner counters in the GaGa 'a' glyphs are holes in
            # the even-odd VectorDrawable; paint them with the brand background.
            area = polygon_area(points)
            xs = [p[0] for p in points]
            ys = [p[1] for p in points]
            cx, cy = sum(xs) / len(xs), sum(ys) / len(ys)
            is_counter = area < 150 * SCALE * SCALE and 220 * SCALE < cx < 335 * SCALE and 245 * SCALE < cy < 280 * SCALE
            draw.polygon(points, fill="#00C300" if is_counter else fill)

    canvas.resize((SIZE, SIZE), Image.Resampling.LANCZOS).save(OUT, "PNG", optimize=True)
    print(f"Generated {OUT} from {VECTOR}")


if __name__ == "__main__":
    main()
