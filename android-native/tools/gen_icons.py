#!/usr/bin/env python3
"""Generate fallback Android density icons from the official GaGa vector master."""
from pathlib import Path
import subprocess
import sys
from PIL import Image, ImageDraw
ROOT = Path(__file__).resolve().parent
ANDROID = ROOT.parent
PLAY = ANDROID / "play"
RES = ANDROID / "app" / "src" / "main" / "res"
subprocess.run([sys.executable, str(PLAY / "make_icon.py")], check=True)
master = Image.open(PLAY / "icon-512.png").convert("RGBA")
DENSITIES = {"mipmap-mdpi":48,"mipmap-hdpi":72,"mipmap-xhdpi":96,"mipmap-xxhdpi":144,"mipmap-xxxhdpi":192}
for folder, size in DENSITIES.items():
    out = RES / folder
    out.mkdir(parents=True, exist_ok=True)
    icon = master.resize((size, size), Image.Resampling.LANCZOS)
    icon.save(out / "ic_launcher.png", optimize=True)
    round_icon = icon.copy()
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
    round_icon.putalpha(mask)
    round_icon.save(out / "ic_launcher_round.png", optimize=True)
print("Generated all GaGa fallback launcher densities and the Play Store icon.")
