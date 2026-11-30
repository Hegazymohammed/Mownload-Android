"""Renders docs/icon.png from the same geometry as res/drawable/ic_launcher_foreground.xml (108x108 canvas)."""
import math
from pathlib import Path
from PIL import Image, ImageDraw

S = 1024
k = S / 108
img = Image.new("RGB", (S, S))
d = ImageDraw.Draw(img)
c1, c2 = (255, 95, 109), (255, 166, 64)          # brand gradient, top-left -> bottom-right
for y in range(S):
    for x in range(0, S, 4):
        t = (x + y) / (2 * S)
        d.rectangle([x, y, x + 3, y], fill=tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3)))

def stroke(points, width=7):
    """Round caps + round joins: stamp circles densely along each segment."""
    r = width * k / 2
    for (x1, y1), (x2, y2) in zip(points, points[1:]):
        steps = int(math.hypot(x2 - x1, y2 - y1) * k / 2) + 1
        for i in range(steps + 1):
            t = i / steps
            x, y = (x1 + (x2 - x1) * t) * k, (y1 + (y2 - y1) * t) * k
            d.ellipse([x - r, y - r, x + r, y + r], fill="white")

stroke([(33, 69), (33, 39), (54, 58), (75, 39), (75, 69)])   # the M
stroke([(54, 58), (54, 76)])                                 # arrow shaft
stroke([(46, 68), (54, 76), (62, 68)])                       # arrow head

mask = Image.new("L", (S, S), 0)
ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * 0.23), fill=255)
out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
out.paste(img, (0, 0), mask)
out.resize((512, 512), Image.LANCZOS).save(Path(__file__).parent / "icon.png")
print("saved docs/icon.png")
