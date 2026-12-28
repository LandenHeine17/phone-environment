#!/bin/bash
# Installs the last release, then this build with its profile next to it the way the app's own updater hands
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
mkdir -p both; cp "$NEW" both/base.apk; cp "${NEW%.apk}.dm" both/base.dm; unzip -v both/base.dm
adb install-multiple -r both/base.apk both/base.dm 2>&1 | tee "$OUT/install.txt"
compiled | tee "$OUT/compiled.txt"
adb logcat -d | grep -iE "artd|dex2oat|profman|dexopt|ArtService|profile|DexMetadata" | tail -60 | tee "$OUT/log.txt"
S ls -laR $(S pm path $P | head -1 | sed 's/package://; s/base.apk//')
: > "$OUT/crash.txt"
case "$(cat "$OUT/compiled.txt")" in *"speed-profile"*) say "ok    compiled while it installed" ;; *) say "FAIL  it wasn't compiled while it installed"; exit 1 ;; esac
