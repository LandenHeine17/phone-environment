#!/bin/bash
# Shows the Wallpaper page with pictures on both screens. Before that it installs the last release, then this build with its profile next to it the way the app's own updater hands
# it over, and checks that Android compiled the app for it right away.
# Usage: install-test.sh old.apk new.apk out-folder
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env
mkdir -p "$OUT"
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
say() { echo "$*" | tee -a "$OUT/result.txt"; }
compiled() { S dumpsys package dexopt | grep -A6 "\[$P\]"; }
adb root > /dev/null; sleep 3; adb wait-for-device
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
adb logcat -c
mkdir -p both; cp "$NEW" both/base.apk; cp "${NEW%.apk}.dm" both/base.dm
adb install-multiple -r both/base.apk both/base.dm 2>&1 | tee "$OUT/install.txt"
compiled | tee "$OUT/compiled.txt"
adb logcat -d | grep -iE "dex2oat|profman|DexMetadata" | tail -40 > "$OUT/log.txt"

python3 -m pip install -q pillow 2>&1 | tail -1
python3 "$(dirname "$0")/landscapes.py" dusk.jpg dawn.jpg
D=/data/data/$P; o=$(S stat -c %u $D)
S am force-stop $P; S mkdir -p $D/files/looks $D/shared_prefs
adb push dusk.jpg /data/local/tmp/ > /dev/null; adb push dawn.jpg /data/local/tmp/ > /dev/null
S "cp /data/local/tmp/dusk.jpg $D/files/looks/mode-0.jpg; cp /data/local/tmp/dawn.jpg $D/files/looks/mode--2.jpg
echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><string name=\"look_0\">Photo|0.15|false|false|15</string><int name=\"photo_version\" value=\"3\" /></map>' > $D/shared_prefs/mode_looks.xml
echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><boolean name=\"on\" value=\"true\" /><string name=\"source\">Photo</string><string name=\"shown\">mode--2.jpg</string><long name=\"at\" value=\"1\" /></map>' > $D/shared_prefs/lock_screen.xml
chown -R $o:$o $D/files/looks $D/shared_prefs; restorecon -R $D"
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Background > /dev/null; sleep 8
S input keyevent KEYCODE_BACK; sleep 1; S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Background > /dev/null; sleep 6
adb exec-out screencap -p > "$OUT/big-wallpaper-home.png"
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
S input tap $((W * 32 / 100)) $((H * 30 / 100)); sleep 3
adb exec-out screencap -p > "$OUT/big-wallpaper-lock.png"
adb logcat -d -b crash > "$OUT/crash.txt"
case "$(cat "$OUT/compiled.txt")" in *"speed-profile"*) say "ok    compiled while it installed" ;; *) say "FAIL  it wasn't compiled while it installed"; exit 1 ;; esac
