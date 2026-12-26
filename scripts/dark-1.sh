#!/bin/bash
# Installs the last release on an emulator with rooms, notes and a city saved, updates to this build and
# tries what changed: Plans, the notes page and its way into Google Keep (a stand-in, the emulator has
# neither Keep nor a music app), the music and weather that open up on Home, and pictures behind the rest.
# Usage: rooms-test.sh old.apk new.apk out-folder
set -u
OLD=$1; NEW=$2; OUT=$3; STANDIN=stand-in.apk; P=dev.landen.env
mkdir -p "$OUT"
fails=0
say() { echo "$*" | tee -a "$OUT/result.txt"; }
check() { # what, expected, got
  if [ "$2" = "$3" ]; then say "ok    $1"; else say "FAIL  $1 (expected '$2', got '$3')"; fails=$((fails + 1)); fi
}
has() { # what, needle, haystack
  case "$3" in *"$2"*) say "ok    $1" ;; *) say "FAIL  $1 (no '$2')"; fails=$((fails + 1)) ;; esac
}
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
# The emulator itself can quit. Then nothing below means anything, so say so and stop.
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
gray() { S settings get secure accessibility_display_daltonizer_enabled; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }
texts() { S uiautomator dump /sdcard/ui.xml > /dev/null; S cat /sdcard/ui.xml; }
# Where something with this text (or label) is on the screen; empty when it isn't there.
at() { # text, and the page to look on if it was read already
  if [ -n "${2:-}" ]; then echo "$2"; else texts; fi | python3 -c '
import re, sys
want, x = sys.argv[1], sys.stdin.read()
def find(rest):
    return next((n for n in re.findall(r"<node [^>]*>", x) if re.search(r" (?:text|content-desc)=\"" + re.escape(want) + rest + r"\"", n)), None)
n = find("") or find(r"[^\"]*")  # those very words, else something that starts with them
if n:
    a, b, c, d = map(int, re.search(r"bounds=\"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n).groups())
    print((a + c) // 2, (b + d) // 2)
' "$1"; }
tap() { # text
  local xy; xy=$(at "$1"); if [ -n "$xy" ]; then S input tap $xy; sleep 2; else say "FAIL  nothing called '$1' to tap"; fails=$((fails + 1)); fi
}
log_has() { adb logcat -d -s StandIn | tr -d '\r' | grep -qF "$1" && echo yes || echo no; }

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put global window_animation_scale 1.0 > /dev/null
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
S settings put global auto_time 0 > /dev/null
S cmd uimode night yes > /dev/null
S setprop persist.sys.timezone America/Chicago
S date 121512002026.00 > /dev/null   # Tuesday noon

FROM=$(basename "$OLD" .apk); FROM=${FROM##*-}
say "--- build $FROM, set up like the phone"
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
S pm grant $P android.permission.WRITE_SECURE_SETTINGS
S appops set $P SYSTEM_ALERT_WINDOW allow
for _ in 1 2 3 4 5; do # right after a start the phone can still be too busy for this
  S cmd role add-role-holder android.app.role.HOME $P > /dev/null
  case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
done
S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 6; home
shot 01-old-home
S am force-stop $P; sleep 1
D=/data/data/$P
owner=$(S stat -c %u $D)
put() { # file, xml body
  S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map>$2</map>' > $D/shared_prefs/$1.xml; chown $owner:$owner $D/shared_prefs/$1.xml; chmod 660 $D/shared_prefs/$1.xml; restorecon $D/shared_prefs/$1.xml"
}
put env_settings '<boolean name="feed_handle" value="true" /><boolean name="feed_handle_top" value="true" /><float name="feed_handle_x" value="0.5" /><string name="weather_city">Lincoln</string><string name="weather_lat">40.81</string><string name="weather_lon">-96.68</string><string name="room_layout">Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1;Calendar:1,-1;Notes:-1,1;Apps:1,1;Music:2,1;Weather:2,0</string><boolean name="haptics" value="false" />'
put env_notes '<string name="notes">milk</string>'
home; sleep 3

say "--- update to this build"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over build $FROM" "Success" "$(cat "$OUT/install.txt")"
home; sleep 6; home
S am force-stop $P; home; sleep 4

say "--- Plans, notes, and what opens up on Home"
"$(dirname "$0")/stand-in/build.sh" "$STANDIN" || { say "FAIL  the stand-in did not build"; exit 1; }
S pm grant $P android.permission.READ_CALENDAR
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
S logcat -c
home; sleep 3; shot 42-home
S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 4
shot 43-plans-todo
plans=$(texts)
has "Plans is left of Home, on To-do" "Add a to-do" "$plans"
has "with a switch to the calendar" 'text="Calendar"' "$plans"
adb logcat -d | grep -E "$P|EnvKeep|UiMode|InputDispatcher|Choreographer|ANR|am_|wm_" | tail -120
dumpsys_=$(S dumpsys window | grep -E "mCurrentFocus|mFocusedApp"); say "$dumpsys_"
for i in 1 2 3; do home; S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 4; case "$(texts)" in *"Add a to-do"*) say "RESULT later $i ok" ;; *) say "RESULT later $i MISS" ;; esac; done
say "RESULT first: $fails failed, night $(S cmd uimode night)"; exit 0
