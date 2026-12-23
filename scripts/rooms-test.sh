#!/bin/bash
# Installs the last release on an emulator with rooms, notes and a city saved, updates to this build and
# tries what moved: Plans, notes and Google Keep (a stand-in, the emulator has neither Keep nor a music
# app), and the music and weather that open up on Home.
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
at() { texts | python3 -c '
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
tap Calendar; shot 44-plans-calendar
has "the switch shows the calendar" "from Google Calendar" "$(texts)"
S input keyevent KEYCODE_BACK; sleep 3
has "Back goes Home from there" "Search apps" "$(texts)"
to_notes() { home; sleep 2; S input swipe $((W * 25 / 100)) $((H * 75 / 100)) $((W * 85 / 100)) $((H * 30 / 100)) 250; sleep 4; }
to_notes
notes=$(texts)
has "Notes says Keep isn't here" "Google Keep isn" "$notes"
has "and still has the old page" 'text="milk"' "$notes"
tap "Write a note"; S input text "gate%s4417"; sleep 1; tap Add
S input keyevent KEYCODE_BACK; sleep 2; shot 45-notes-without-keep
has "a note waits without Keep" "Not in Keep yet" "$(texts)"
adb install -r "$STANDIN" > /dev/null 2>&1 || say "FAIL  the stand-in didn't install"
to_notes
tap "Send to Keep"; shot 46-share
check "sending hands it to Keep" yes "$(log_has "note: gate 4417")"
to_notes
has "and it's no longer waiting" "Opened in Keep lately" "$(texts)"
tap "Send to Keep"
check "the old page can go too" yes "$(log_has "note: milk")"
to_notes
has "and stays until you delete it" 'text="milk"' "$(texts)"
tap "Add a note to Keep"; S input text "robot%sparts"; sleep 1; tap Add
check "a new note opens Keep with the words in" yes "$(log_has "note: robot parts")"
to_notes
tap "Show my Keep notes"; shot 47-pick-widget; tap "Note list"; sleep 2; shot 48-allow
case "$(at Create)" in "") ;; *) tap Create ;; esac
sleep 3; shot 49-keep-widget
has "Keep's widget shows in the room" "Stand-in note list" "$(texts)"
S am force-stop $P; to_notes
has "and is still there after a restart" "Stand-in note list" "$(texts)"

home; sleep 2
S am start -n com.google.android.keep/standin.Player > /dev/null; sleep 3; home; sleep 3
shot 54-home-music
S input tap $(at Pause); sleep 3
has "what's playing shows on Home" "Paper Lanterns" "$(texts)"
tap Expand; shot 55-music-open
music=$(texts)
has "it opens up" "Collapse" "$music"
has "with what's next" "Slow Morning" "$music"
has "and the player's own button" 'content-desc="Like"' "$music"
tap Like; check "which works" yes "$(log_has "player: pressed like")"
tap "Prairie Lights"; check "a song in the list can be picked" yes "$(log_has "player: jump 3")"
S input keyevent KEYCODE_BACK; sleep 2
has "Back folds it up again" "Expand" "$(texts)"
S am start -n com.google.android.keep/standin.Player --ez queue false > /dev/null; sleep 3; home; sleep 3
S input tap $(at Pause); sleep 3
tap Expand; shot 56-music-no-queue
case "$(texts)" in *"UP NEXT"*) say "FAIL  an empty list of what's next shows"; fails=$((fails + 1)) ;; *) say "ok    without a queue that part is left out" ;; esac
home; sleep 2
has "Home folds it up too" "Expand" "$(texts)"
wx=$(texts | grep -oE 'text="-?[0-9]+°"' | head -1 | sed 's/text="//; s/"//')
if [ -n "$wx" ]; then
  tap "$wx"; sleep 2; shot 57-weather-open
  has "the weather opens from next to the clock" "Updated" "$(texts)"
  tap Collapse
  has "and folds up" "Expand" "$(texts)"
else say "FAIL  no weather next to the clock"; fails=$((fails + 1)); fi
S am force-stop com.google.android.keep

alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) say "FAIL  something crashed (crash.txt)"; fails=$((fails + 1)) ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
