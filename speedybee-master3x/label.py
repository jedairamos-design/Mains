"""Draws part labels on renders/exploded.png using renders/anchors.json."""
import json, os
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__))
img = Image.open(f"{HERE}/renders/exploded.png").convert("RGB")
W, H = img.size; canvas = img; pad = 0; d = ImageDraw.Draw(canvas)
font = ImageFont.load_default(size=int(H / 52))
pts = [(a["label"], pad + a["x"] * W, a["y"] * H) for a in json.load(open(f"{HERE}/renders/anchors.json"))]
pts.sort(key=lambda p: p[1])
half = (len(pts) + 1) // 2
for side, group in ((0, pts[:half]), (1, pts[half:])):
    group = sorted(group, key=lambda p: p[2])
    for i, (label, x, y) in enumerate(group):
        ly = H * (.14 + .74 * i / max(1, len(group) - 1))
        tw = d.textlength(label, font=font)
        tx = 30 if side == 0 else canvas.width - 30 - tw
        start = tx + tw + 14 if side == 0 else tx - 14
        d.line([(start, ly), (x, y)], fill=(90, 100, 115), width=2)
        d.ellipse([x - 5, y - 5, x + 5, y + 5], fill=(20, 24, 32))
        d.text((tx, ly), label, font=font, fill=(20, 24, 32), anchor="lm")
d.text((30, 34), "SpeedyBee Master 3X  |  DJI O4 Pro  |  exploded view", font=ImageFont.load_default(size=int(H / 36)), fill=(10, 12, 18))
canvas.save(f"{HERE}/renders/exploded_labeled.png")
