#!/bin/bash
# Does the first swipe after a start get through? Last release and this build, phone light and dark.
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env; mkdir -p "$OUT"
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
say() { echo "$*" | tee -a "$OUT/result.txt"; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }
texts() { S uiautomator dump /sdcard/ui.xml > /dev/null; S cat /sdcard/ui.xml; }
adb root > /dev/null; sleep 3; adb wait-for-device
S settings put system screen_off_timeout 1800000; S svc power stayon true
start() { adb install -r -g "$1" > /dev/null; S pm grant $P android.permission.WRITE_SECURE_SETTINGS; S appops set $P SYSTEM_ALERT_WINDOW allow
  for _ in 1 2 3; do S cmd role add-role-holder android.app.role.HOME $P > /dev/null; sleep 2; done
  S dumpsys deviceidle whitelist +$P > /dev/null; home; sleep 6; }
W=$(S wm size | grep -oE "[0-9]+x[0-9]+" | tail -1); H=${W#*x}; W=${W%x*}
try() { # label
  local r=""
  for i in 1 2 3 4; do
    S am force-stop $P; S logcat -c; home; sleep 6; home
    S log -t SWIPE start; S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; S log -t SWIPE end; sleep 3
    case "$(texts)" in *"Add a to-do"*) r="$r ok" ;; *) r="$r MISS" ;; esac
    S logcat -d | grep -E "SWIPE|EnvKeep|Choreographer|$P|uimode|UiMode|InputDispatcher" | tail -60 > "$OUT/$1-$i.txt"
  done
  say "RESULT $1, setting $(S settings get secure ui_night_mode), $(S cmd uimode night), car: $(S cmd uimode car):$r"
}
start "$OLD"; S cmd uimode night no; try old-light; S cmd uimode night yes; try old-dark
S cmd uimode night no; start "$NEW"; try new-light-made-dark
S cmd uimode night yes; try new-dark-by-hand
for f in "$OUT"/new-light-made-dark-1.txt "$OUT"/old-light-1.txt; do echo "--- $f"; cat "$f"; done
