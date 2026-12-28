"""Fills the test Immich that immich-server.sh started. With "add" or "remove N" it changes the album later on.
Each photo is one color, so a screenshot shows which one is up: photo 1 (the newest) is hue 0, and so on."""
import colorsys
import datetime
import io
import json
import sys

import requests
from PIL import Image, ImageDraw

URL = "http://localhost:2283/api"
s = requests.Session()


def call(method, path, **k):
    r = s.request(method, f"{URL}/{path}", timeout=60, **k)
    if not r.ok:
        sys.exit(f"{method} {path}: {r.status_code} {r.text[:400]}")
    return r.json() if r.text else None


def upload(n, hue, size):
    w, h = size
    img = Image.new("RGB", size, tuple(int(255 * c) for c in colorsys.hsv_to_rgb(hue / 360, 0.75, 0.75)))
    ImageDraw.Draw(img).text((w // 3, h // 8), str(n), fill="white")
    # Held upright: the sensor's picture lies on its side with a note that says which way is up.
    exif = Image.Exif()
    if h > w and n % 2:
        img = img.transpose(Image.ROTATE_90)
        exif[0x0112] = 6
    taken = datetime.datetime(2026, 6, 1, 12) - datetime.timedelta(minutes=n)
    exif[0x0132] = taken.strftime("%Y:%m:%d %H:%M:%S")
    b = io.BytesIO()
    img.save(b, "JPEG", quality=90, exif=exif)
    at = taken.strftime("%Y-%m-%dT%H:%M:%S.000Z")
    form = {"fileCreatedAt": at, "fileModifiedAt": at}
    if version < 3:
        form |= {"deviceAssetId": f"t{n}", "deviceId": "test"}
    return call("POST", "assets", data=form, files={"assetData": (f"{n}.jpg", b.getvalue(), "image/jpeg")})["id"]


version = requests.get(f"{URL}/server/version", timeout=20).json()["major"]
who = {"email": "test@example.com", "password": "only-for-this-test"}
if sys.argv[1] in ("add", "remove"):
    state = json.load(open("immich.json"))
    s.headers["Authorization"] = "Bearer " + call("POST", "auth/login", json=who)["accessToken"]
    if sys.argv[1] == "add":
        ids = [upload(0, 300, (3000, 4000))]
        call("PUT", f"albums/{state['album']}/assets", json={"ids": ids})
    else:
        call("DELETE", f"albums/{state['album']}/assets", json={"ids": [state["photos"][int(sys.argv[2]) - 1]]})
    sys.exit()

count = int(sys.argv[1])
call("POST", "auth/admin-sign-up", json=who | {"name": "Test"})
s.headers["Authorization"] = "Bearer " + call("POST", "auth/login", json=who)["accessToken"]
big = count <= 20
photos = [upload(n, (n - 1) * 45 if big else n % 360, (3000, 4000) if big else (320 + n % 50, 240 + n // 50)) for n in range(1, count + 1)]
trashed = upload(901, 20, (400, 300))
outside = upload(902, 200, (400, 300))
album = call("POST", "albums", json={"albumName": "Wallpapers", "assetIds": photos + [trashed]})["id"]
call("POST", "albums", json={"albumName": "Another one", "assetIds": [outside]})
call("DELETE", "assets", json={"ids": [trashed]})
READ = ["album.read", "asset.read", "asset.view"]
key = call("POST", "api-keys", json={"name": "phone", "permissions": READ + ["asset.download"]})["secret"]
weak = call("POST", "api-keys", json={"name": "weak", "permissions": READ})["secret"]
json.dump({"album": album, "photos": photos}, open("immich.json", "w"))
with open("immich.env", "w") as f:
    f.write(f"IMMICH_URL=http://127.0.0.1:2283\nIMMICH_KEY={key}\nIMMICH_WEAK_KEY={weak}\nIMMICH_COUNT={count}\n")
# The small copies are made in the background.
import time

for _ in range(120):
    r = s.get(f"{URL}/assets/{photos[-1]}/thumbnail?size=preview", timeout=60)
    if r.ok:
        break
    time.sleep(2)
print("Immich", version, "is ready with", len(photos), "photos")
