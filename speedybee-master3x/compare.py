"""Side-by-side of a reference photo and a render: python compare.py photo render out"""
import sys
from PIL import Image, ImageDraw, ImageFont
a, b = (Image.open(p).convert("RGB").resize((1000, 1000)) for p in sys.argv[1:3])
c = Image.new("RGB", (2000, 1060), "white"); c.paste(a, (0, 60)); c.paste(b, (1000, 60))
d = ImageDraw.Draw(c); f = ImageFont.load_default(size=30)
d.text((30, 18), "Your photo", font=f, fill="black"); d.text((1030, 18), "My render", font=f, fill="black")
c.save(sys.argv[3], quality=92)
