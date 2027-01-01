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
S settings put global auto_time_zone 0 > /dev/null # or the pretend network puts the zone back to UTC now and then
S setprop persist.sys.timezone America/Chicago
S date "$(TZ=America/Chicago date -d "next tuesday 12:00" +%m%d%H%M%Y.%S)" > /dev/null   # Tuesday noon, ahead of today: a certificate renewed since then would be refused as not valid yet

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
for i in 1 2 3; do # right after a start this slow emulator can miss a swipe (the releases before too)
  S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 4
  plans=$(texts); case "$plans" in *"Add a to-do"*) break ;; esac
  say "swipe $i to Plans was missed"
done
shot 43-plans-todo
has "Plans is left of Home, on To-do" "Add a to-do" "$plans"
has "with a switch to the calendar" 'text="Calendar"' "$plans"
tap Calendar; shot 44-plans-calendar
has "the switch shows the calendar" 'text="Month"' "$(texts)"
S input keyevent KEYCODE_BACK; sleep 3
has "Back goes Home from there" "Search apps" "$(texts)"
to_notes() { home; sleep 2; S input swipe $((W * 25 / 100)) $((H * 75 / 100)) $((W * 85 / 100)) $((H * 30 / 100)) 250; sleep 4; }
type_note() { tap "Write a note"; S input text "$1"; sleep 1; tap Add; S input keyevent KEYCODE_BACK; sleep 2; }
to_notes; shot 45-notes-first
has "Notes has what was on the old page" 'text="milk"' "$(texts)"
type_note "gate%s4417"
has "a note you type is on the page" 'text="gate 4417"' "$(texts)"
S am force-stop $P; home; sleep 4; to_notes # Home is still starting for a moment, and a swipe then goes nowhere
has "and still there after a restart" 'text="gate 4417"' "$(texts)"
tap "gate 4417"; tap Keep; shot 46-keep-menu
has "without Keep it offers to get it" "Get Google Keep" "$(texts)"
S input keyevent KEYCODE_BACK; sleep 1
adb install -r "$STANDIN" > /dev/null 2>&1 || say "FAIL  the stand-in didn't install"
to_notes; tap "gate 4417"; tap Keep; tap "Add to Keep"; shot 47-share
check "Add to Keep opens Keep with the words in" yes "$(log_has "note: gate 4417")"
to_notes
has "and the note stays" 'text="gate 4417"' "$(texts)"
tap "gate 4417"; tap Keep; tap "Move to Keep"
S input keyevent KEYCODE_BACK; sleep 3; shot 48-moved
has "after Move it asks if it arrived" "Is it in Google Keep now?" "$(texts)"
tap "Yes, remove it here"
gone=$(texts); S input tap $(at Undo "$gone"); sleep 2
case "$gone" in *'text="gate 4417"'*) say "FAIL  the moved note is still on the page"; fails=$((fails + 1)) ;; *) say "ok    then it leaves the page" ;; esac
has "and Undo brings it back" 'text="gate 4417"' "$(texts)"
tap "New note"; S input text "Shop"; S input keyevent KEYCODE_ENTER; sleep 1; tap List; S input text "tape"; S input keyevent KEYCODE_ENTER; S input text "glue"; sleep 1; shot 49-list
has "a list carries on with boxes" "☐ glue" "$(texts)"
S input keyevent KEYCODE_BACK; S input keyevent KEYCODE_BACK; sleep 2; shot 50-notes
notes=$(texts)
has "and shows on the page" "Shop" "$notes"
home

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
else echo | openssl s_client -connect api.open-meteo.com:443 -servername api.open-meteo.com 2>/dev/null | openssl x509 -noout -dates; say "FAIL  no weather next to the clock"; fails=$((fails + 1)); fi
S am force-stop com.google.android.keep

say "--- pictures behind the other screens"
S am force-stop com.google.android.keep
# How much of the screen is a color: pink (the wallpaper) or green (a photo), under any shade.
tint() { adb exec-out screencap | python3 -c '
import struct, sys
d = sys.stdin.buffer.read(); w, h = struct.unpack("<II", d[:8]); px = d[-w * h * 4:]
n = hit = 0
for i in range(0, len(px) - 4, 4 * 97):
    r, g, b = px[i], px[i + 1], px[i + 2]; n += 1
    pink = r > 25 and b > 25 and g < 0.7 * min(r, b) and abs(r - b) < 0.35 * max(r, b)
    green = g > 25 and max(r, b) < 0.7 * g
    hit += pink if sys.argv[1] == "pink" else green
print(100 * hit // n)' "$1"; }
sees() { # what, color, at least this much of the screen
  local t; t=$(tint "$2"); if [ "$t" -ge "$3" ]; then say "ok    $1 ($t% $2)"; else say "FAIL  $1 ($t% $2, wanted $3%)"; fails=$((fails + 1)); fi
}
black() { local t; t=$(tint "$2"); if [ "$t" -le 5 ]; then say "ok    $1"; else say "FAIL  $1 ($t% $2)"; fails=$((fails + 1)); fi; }
page() { S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE $1 > /dev/null; sleep 3; }
S am start -n com.google.android.keep/standin.Paint > /dev/null; sleep 5
check "a bright wallpaper is set" yes "$(log_has "wallpaper set")"
home; sleep 2
to_notes; black "Notes is black until you turn it on" pink
page OtherScreens; shot 60-pictures-off
tap "Show a picture behind them"; sleep 2; shot 61-pictures-on
sees "Settings shows the wallpaper right away" pink 25
to_notes; shot 62-notes-wallpaper; sees "Notes shows the wallpaper" pink 40
home; sleep 1; S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 4; shot 63-plans-wallpaper; sees "Plans does" pink 40
home; sleep 1; S input swipe $((W / 2)) $((H * 75 / 100)) $((W / 2)) $((H * 30 / 100)) 250; sleep 4; S input keyevent KEYCODE_ESCAPE; sleep 1; shot 64-search-wallpaper; sees "Search does" pink 25
for r in feed review feedback learned; do
  S am start -n $P/.MainActivity --es $P.SCREEN $r > /dev/null; sleep 5; shot 65-$r-wallpaper; sees "$r does" pink 25
done
S am force-stop $P; page Main; shot 66-settings-wallpaper; sees "Settings still does after a restart" pink 25
home; sleep 2; S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 75 / 100)) $((H / 2)) 4000 & sleep 2.5; shot 66-between-rooms; wait; sleep 3
page OtherScreens; S input swipe $((W / 2)) $((H * 80 / 100)) $((W / 2)) $((H * 45 / 100)) 400; sleep 1
S input swipe $((W / 2)) $((H * 80 / 100)) $((W / 2)) $((H * 30 / 100)) 400; sleep 1 # Settings is the last one
tap Settings; tap Black; sleep 2; shot 67-settings-black; black "Settings can be black on its own" pink

# A photo: made here, since the test can't use the picker.
python3 -c '
import struct, zlib
w, h = 600, 1300
row = b"\0" + bytes((120, 255, 120)) * w
c = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
open("photo.png", "wb").write(b"\x89PNG\r\n\x1a\n" + c(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + c(b"IDAT", zlib.compress(row * h)) + c(b"IEND", b""))'
S am force-stop $P; S mkdir -p $D/files/looks
adb push photo.png /data/local/tmp/photo.png > /dev/null
S "cp /data/local/tmp/photo.png $D/files/looks/mode-0.jpg; chown -R $owner:$owner $D/files/looks; restorecon -R $D/files/looks"
put mode_looks '<string name="look_0">Photo|0.30|false|false|15</string><string name="screens">on=true;another=false</string><int name="photo_version" value="3" />'
to_notes; shot 68-notes-photo; sees "with a photo on Home, Notes shows that" green 40
page Main; shot 69-settings-photo; sees "and Settings" green 25
other() { S am start -a android.intent.action.SHOW_ALARMS > /dev/null; sleep 3; }
other; S am start -n $P/.handle.FeedOverlayActivity > /dev/null; sleep 3; shot 70-pulled-feed-photo; sees "and the Feed pulled down in another app" green 40
S input keyevent KEYCODE_BACK; sleep 1
S pm grant $P android.permission.RECORD_AUDIO
S am start -n $P/.voice.CommandActivity > /dev/null; sleep 3; shot 71-shake-photo; sees "and the shake pop-up" green 5
home; sleep 3; shot 72-home-photo
S input keyevent KEYCODE_BACK

alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) say "FAIL  something crashed (crash.txt)"; fails=$((fails + 1)) ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
