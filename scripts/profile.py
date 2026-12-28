"""Puts the profile the build made for Android 12 and up next to its APK, saying which app and version it's for.
Usage: profile.py build/outputs/apk/release package versionCode out.dm"""
import json, pathlib, sys, zipfile

where, package, version, out = sys.argv[1:]
found = sorted(pathlib.Path(where).glob("baselineProfiles/*/*.dm"), key=lambda p: int(p.parent.name))
if not found:
    sys.exit(print(f"no profile in {where}"))
with zipfile.ZipFile(found[-1]) as old, zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as new:
    for name in old.namelist():
        new.writestr(name, old.read(name))
    if "manifest.json" not in old.namelist():
        new.writestr("manifest.json", json.dumps({"packageName": package, "versionCode": int(version)}))
    print(found[-1], "->", out, new.namelist())
