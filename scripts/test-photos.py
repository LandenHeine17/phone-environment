"""Makes photos for pictures-test.sh the way a phone's camera saves them: 12 megapixels, and an upright
photo stored lying on its side with a note (EXIF) that says which way is up. The face is NASA's public
domain portrait of Eileen Collins, which comes with scikit-image."""
import os
import sys

import numpy as np
from PIL import Image
from skimage import data

out = sys.argv[1]
rng = np.random.default_rng(3)
W, H = 4000, 3000
face = Image.fromarray(data.astronaut()).crop((130, 0, 330, 260))  # head and shoulders


def scene(w, h, color):
    """Something with the detail of a real photo, so it takes as long to open."""
    y = np.linspace(0.45, 1.0, h)[:, None, None]
    base = np.ones((h, w, 3)) * np.array(color) * y
    noise = rng.normal(0, 14, (h // 4, w // 4, 1)).repeat(4, 0).repeat(4, 1)
    return Image.fromarray((base + noise).clip(0, 255).astype("uint8"))


def put(img, cx, cy, size):
    f = face.resize((size, int(size * 1.3)), Image.LANCZOS)
    img.paste(f, (int(cx * img.width - size / 2), int(cy * img.height - size * 0.65)))
    return img


def save(img, folder, name, sideways=False, note=True):
    os.makedirs(f"{out}/{folder}", exist_ok=True)
    exif = Image.Exif()
    if sideways:  # held upright: the sensor's picture lies on its side, and 6 says to turn it a quarter to the right
        img = img.transpose(Image.ROTATE_90)
        if note:  # without it: a copy made by build 106 or before
            exif[0x0112] = 6
    img.save(f"{out}/{folder}/{name}.jpg", quality=93, exif=exif)


for i in range(10):
    color = [(90, 140, 200), (200, 120, 90), (90, 170, 110), (160, 110, 190), (190, 170, 90)][i % 5]
    save(scene(W, H, color), "big", f"{i:03d}")
save(put(scene(W, H, (90, 140, 200)), 0.14, 0.45, 700), "left", "000")
save(put(scene(H, W, (90, 170, 110)), 0.30, 0.25, 800), "turned", "000", sideways=True)
save(put(scene(H, W, (190, 120, 150)), 0.30, 0.25, 800), "lost", "000", sideways=True, note=False)
g = scene(W, H, (200, 150, 90))
for cx in (0.12, 0.72, 0.88):
    put(g, cx, 0.42, 520)
save(g, "group", "000")
