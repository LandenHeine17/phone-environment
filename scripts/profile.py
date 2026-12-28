"""Puts the profile the build made for this app's phones next to its APK, saying which app and version it's for.
Usage: profile.py build/outputs/apk/release package versionCode out.dm"""
import json, pathlib, sys, zipfile

where, package, version, out = sys.argv[1:]
where = pathlib.Path(where)
sets = json.loads((where / "output-metadata.json").read_text()).get("baselineProfiles", [])
# One for Android 9 to 11, and one for every version since. Each only reads its own.
found = [p for s in sets if s["maxApi"] >= 34 for p in s["baselineProfiles"]]
if not found:
    sys.exit(print(f"no profile in {where}"))
with zipfile.ZipFile(where / found[0]) as old, zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as new:
    for name in old.namelist():
        new.writestr(name, old.read(name))
    if "manifest.json" not in old.namelist():
        new.writestr("manifest.json", json.dumps({"packageName": package, "versionCode": int(version)}))
    print(found[0], "->", out, new.namelist())
