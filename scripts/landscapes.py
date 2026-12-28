"""Two made-up landscapes to show the Wallpaper page with: landscapes.py dusk.jpg dawn.jpg"""
import math, random, sys
from PIL import Image, ImageDraw, ImageFilter

W, H = 1080, 2340
LOOKS = [
    (7, [(24, 22, 60), (96, 52, 120), (236, 120, 110), (255, 190, 130)], (255, 226, 190), (760, 1180, 90)),
    (21, [(14, 52, 96), (42, 120, 160), (150, 205, 205), (246, 232, 200)], (255, 250, 230), (300, 980, 70)),
]


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


for path, (seed, sky, sun, (sx, sy, r)) in zip(sys.argv[1:], LOOKS):
    rnd = random.Random(seed)
    im = Image.new("RGB", (W, H))
    d = ImageDraw.Draw(im)
    horizon = 1500
    for y in range(H):
        t = min(y / horizon, 0.999) * (len(sky) - 1)
        d.line([(0, y), (W, y)], fill=mix(sky[int(t)], sky[int(t) + 1], t % 1))
    glow = Image.new("L", (W, H))
    ImageDraw.Draw(glow).ellipse([sx - r * 3, sy - r * 3, sx + r * 3, sy + r * 3], fill=110)
    im.paste(Image.new("RGB", (W, H), sun), mask=glow.filter(ImageFilter.GaussianBlur(120)))
    d = ImageDraw.Draw(im)
    d.ellipse([sx - r, sy - r, sx + r, sy + r], fill=sun)
    for k in range(5):
        base = 1250 + k * 200
        waves = [(rnd.uniform(0.002, 0.012), rnd.uniform(0, 6.3), rnd.uniform(18, 95 - k * 8)) for _ in range(6)]
        top = [(x, base - sum(a * abs(math.sin(x * f + p)) for f, p, a in waves)) for x in range(0, W + 6, 6)]
        d.polygon(top + [(W, H), (0, H)], fill=mix(sky[2], mix(sky[0], (0, 0, 0), 0.55), 0.3 + k * 0.17))
    im.filter(ImageFilter.GaussianBlur(1)).save(path, quality=92)
