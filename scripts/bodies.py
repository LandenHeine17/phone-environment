import base64, gzip, io, json, subprocess, urllib.parse, urllib.request
import cv2, mediapipe as mp
from mediapipe.tasks import python as t
from mediapipe.tasks.python import vision as v

UA = {"User-Agent": "phone-env-ci-test"}
API = "https://commons.wikimedia.org/w/api.php?format=json&"
def ask(**q): return json.load(urllib.request.urlopen(urllib.request.Request(API + urllib.parse.urlencode(q), headers=UA)))
found = {}
for q in ["push-up", "push-ups", "pushups", "press-up", "pushup exercise"]:
    r = ask(action="query", generator="search", gsrsearch=q + " filetype:video", gsrnamespace=6, gsrlimit=40, prop="videoinfo", viprop="size|url|extmetadata", viextmetadatafilter="LicenseShortName")
    for p in r.get("query", {}).get("pages", {}).values():
        i = p["videoinfo"][0]; found[p["title"][5:]] = (i.get("duration", 0), i["width"], i["height"], i["size"], i.get("extmetadata", {}).get("LicenseShortName", {}).get("value"))
for k, x in sorted(found.items()): print("FOUND", k, x)

names = ["Kettlebell_crush_grip_push-up.webm", "Navy-seal-buds-training-push-ups.ogv", "Army_Combat_Fitness_Test-_Hand-Release_Push-Up_(HRP)_(Event_3).webm", "Conditioning_Drill-_Eight_Count_T_Push-Up.webm"]
names += [k for k, x in found.items() if any(w in k.lower().replace("-", " ") for w in ("push up", "pushup", "press up")) and x[0] < 240 and x[3] < 90e6 and k.replace(" ", "_") not in names][:12]
for n, name in enumerate(names):
    try:
        f = f"clip{n}"; subprocess.run(["curl", "-sSfL", "-A", UA["User-Agent"], "-o", f, "https://commons.wikimedia.org/wiki/Special:FilePath/" + urllib.parse.quote(name)], check=True)
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", f, "-t", "150", "-an", "-vf", "fps=12,scale=640:-2", f + ".mp4"], check=True)
        cap = cv2.VideoCapture(f + ".mp4"); out = io.StringIO(); k = 0; seen = 0
        det = v.PoseLandmarker.create_from_options(v.PoseLandmarkerOptions(base_options=t.BaseOptions(model_asset_path="pose.task"), running_mode=v.RunningMode.VIDEO))
        while True:
            ok, img = cap.read()
            if not ok: break
            h, w = img.shape[:2]; ms = int(k * 1000 / 12); k += 1
            r = det.detect_for_video(mp.Image(image_format=mp.ImageFormat.SRGB, data=cv2.cvtColor(img, cv2.COLOR_BGR2RGB)), ms)
            if not r.pose_landmarks: out.write(f"arms {ms} {w} {h} - -\n"); continue
            seen += 1; p = r.pose_landmarks[0]
            def arm(*i): return ",".join(f"{p[j].x * w:.0f},{p[j].y * h:.0f}" for j in i) + f",{min(min(p[j].visibility, p[j].presence) for j in i):.2f}"
            out.write(f"arms {ms} {w} {h} {arm(11, 13, 15)} {arm(12, 14, 16)}\n")
        print(f"CLIP {n} {name} {k} frames, {seen} with a body")
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", f + ".mp4", "-vf", "fps=1,scale=160:-1,drawtext=text='%{pts\\:hms}':fontsize=16:fontcolor=yellow:box=1:boxcolor=black,tile=10x9", "-frames:v", "1", "-q:v", "9", f + ".jpg"])
        print("SHEET", n, base64.b64encode(open(f + ".jpg", "rb").read()).decode())
        print("ARMS", n, base64.b64encode(gzip.compress(out.getvalue().encode())).decode(), flush=True)
    except Exception as e: print("CLIP", n, name, "failed:", repr(e)[:200])
