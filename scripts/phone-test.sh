#!/bin/bash
# Installs the last release on an emulator, sets it up the way it is on the phone, updates to this
# build and tries the parts a unit test can't reach: the update itself, the laptop permission, the
# strip, the Settings app, and Wind-down turning the screen gray at 11 PM and back at 6 AM.
# Usage: phone-test.sh old.apk new.apk out-folder stand-in.apk
set -u
OLD=$1; NEW=$2; OUT=$3; STANDIN=$4; P=dev.landen.env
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
for n in re.findall(r"<node [^>]*>", x):
    if re.search(r" (?:text|content-desc)=\"" + re.escape(want) + r"[^\"]*\"", n):
        a, b, c, d = map(int, re.search(r"bounds=\"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n).groups())
        print((a + c) // 2, (b + d) // 2); break
' "$1"; }
tap() { # text
  local xy; xy=$(at "$1"); if [ -n "$xy" ]; then S input tap $xy; sleep 2; else say "FAIL  nothing called '$1' to tap"; fails=$((fails + 1)); fi
}
log_has() { adb logcat -d -s StandIn | tr -d '\r' | grep -qF "$1" && echo yes || echo no; }
until_is() { # seconds, expected, command...
  local n=$1 want=$2 got=""; shift 2
  for _ in $(seq "$n"); do got=$("$@"); [ "$got" = "$want" ] && break; sleep 1; done; echo "$got"
}

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put global window_animation_scale 1.0 > /dev/null
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
S settings put global auto_time 0 > /dev/null
S setprop persist.sys.timezone America/Chicago
S date 121512002026.00 > /dev/null   # Tuesday noon

FROM=$(basename "$OLD" .apk); FROM=${FROM##*-}
# Build 72 already made Wind-down gray, so there the look starts gray; before that, the update does it.
GRAY=false; [ "$FROM" -ge 72 ] && GRAY=true
say "--- build $FROM, set up like the phone"
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
S pm grant $P android.permission.WRITE_SECURE_SETTINGS
S appops set $P SYSTEM_ALERT_WINDOW allow
S cmd role add-role-holder android.app.role.HOME $P > /dev/null
S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 6; home
shot 01-old-home
S am force-stop $P; sleep 1
D=/data/data/$P
wind=$(S "sqlite3 $D/databases/env.db \"select id from modes where name='Wind-down'\"" 2>/dev/null)
[ -z "$wind" ] && wind=$(S "for f in $D/databases/*.db; do sqlite3 \$f \"select id from modes where name='Wind-down'\"; done" | head -1)
say "Wind-down is mode $wind"
owner=$(S stat -c %u $D)
put() { # file, xml body
  S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map>$2</map>' > $D/shared_prefs/$1.xml; chown $owner:$owner $D/shared_prefs/$1.xml; chmod 660 $D/shared_prefs/$1.xml; restorecon $D/shared_prefs/$1.xml"
}
put env_settings '<boolean name="feed_handle" value="true" /><boolean name="feed_handle_top" value="true" /><float name="feed_handle_x" value="0.5" /><string name="weather_city">Lincoln</string><string name="weather_lat">40.81</string><string name="weather_lon">-96.68</string><string name="room_layout">Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1;Calendar:1,-1;Notes:-1,1;Apps:1,1;Music:2,1;Weather:2,0</string><boolean name="haptics" value="false" />'
put mode_looks "<string name=\"look_$wind\">Gradient|0.60|$GRAY|false|15</string>"
put edge_handle '<long name="snoozed_until" value="9999999999999" />'
put env_notes '<string name="notes">milk</string>'
home; sleep 3
modes_before=$(S "sqlite3 $D/databases/*.db 'select id,name,priority,pinnedApps from modes; select * from mode_rules'" )

say "--- update to this build"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over build $FROM" "Success" "$(cat "$OUT/install.txt")"
has "the laptop permission survived the update" "android.permission.WRITE_SECURE_SETTINGS: granted=true" "$(S dumpsys package $P)"
home; sleep 6; home
shot 02-new-home
names() { S "sqlite3 $D/databases/*.db 'select name from modes order by name'" | tr '\n' ' '; }
check "only the three modes are left" "Morning Normal Wind-down " "$(names)"
S am force-stop $P; home; sleep 4
check "still three after another start" "Morning Normal Wind-down " "$(names)"
has "notes are kept" "milk" "$(S cat $D/shared_prefs/env_notes.xml)"
has "the weather city is kept" "Lincoln" "$(S cat $D/shared_prefs/env_settings.xml)"
has "Wind-down is gray now, the rest of its look unchanged" "Gradient|0.60|true|false|15" "$(S cat $D/shared_prefs/mode_looks.xml)"
case "$(S cat $D/shared_prefs/edge_handle.xml)" in *snoozed_until*) say "FAIL  the hidden pill is still hidden"; fails=$((fails + 1)) ;; *) say "ok    the hidden pill is back" ;; esac

say "--- the strip, over another app"
# Not Android's own Settings: those hide every app's overlays.
other() { S am start -a android.intent.action.SHOW_ALARMS > /dev/null; sleep 3; }
other; sleep 3
strip() { S dumpsys window windows | grep -c "Window #.*$P}" ; }
wm=$(S dumpsys window windows)
echo "$wm" > "$OUT/windows.txt"
has "the strip is there" "ty=APPLICATION_OVERLAY" "$(echo "$wm" | grep -A12 "$P")"
shot 03-strip
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
X=$((W / 2)); top=$(S dumpsys window | grep -m1 -oE "mStatusBarHeight=[0-9]+|statusBars.*frame=\[0,0\]\[[0-9]+,[0-9]+\]" | grep -oE "[0-9]+" | tail -1); top=${top:-66}
Y=$((top + 34)); say "screen ${W}x$H, status bar $top"
S "input motionevent DOWN $X $Y; input motionevent MOVE $X $((Y + 40)); input motionevent MOVE $X $((H / 5)); input motionevent MOVE $X $((H * 3 / 10))"; sleep 3
shot 04-pulling
S "input motionevent MOVE $X $((H * 35 / 100)); input motionevent UP $X $((H * 35 / 100))"; sleep 2
shot 05-peek
has "the Feed peeks" "FeedOverlayActivity" "$(S dumpsys activity activities | grep -m1 topResumedActivity)"
S input tap $X $((H * 8 / 10)); sleep 2
case "$(S dumpsys activity activities | grep -m1 topResumedActivity)" in *FeedOverlay*) say "FAIL  a tap outside didn't close it"; fails=$((fails + 1)) ;; *) say "ok    a tap outside closes it" ;; esac
S input swipe $X $Y $X $((H * 9 / 10)) 500; sleep 3
shot 06-full
S input keyevent KEYCODE_BACK; sleep 2
# The same swipe with Phone Env stopped says what this phone does by itself; the strip mustn't change that.
panel() { # x: how many of 5 pulls from there open the phone's own panel
  local n=0
  for _ in 1 2 3 4 5; do
    S input swipe $1 5 $1 $((H * 2 / 3)) 400; sleep 2
    case "$(S dumpsys window | grep mCurrentFocus)" in *NotificationShade*) n=$((n + 1)) ;; esac
    # Let it close all the way first: a pull while it's still closing does nothing on any phone.
    S cmd statusbar collapse; sleep 3
  done
  echo "$n"
}
say "set up: $(S settings get global device_provisioned) $(S settings get secure user_setup_complete), $(S dumpsys statusbar | grep -m1 -i "mDisabled1")"
S input swipe $X 5 $X $((H * 2 / 3)) 400; sleep 2; shot 07-very-top; S cmd statusbar collapse; sleep 1
with=$(($(panel $X) + $(panel $((W / 5)))))
S am force-stop $P; sleep 1
without=$(($(panel $X) + $(panel $((W / 5)))))
# This emulator misses a few pulls either way (measured: 22 of 24 with the strip, 21 of 24 without),
# so the check is that the strip doesn't make it clearly worse.
say "the phone's own panel opened $with of 10 times with the strip, $without of 10 without Phone Env"
if [ "$with" -ge 6 ] && [ $((without - with)) -le 3 ]; then say "ok    the very top still opens the phone's own panel"; else say "FAIL  the strip gets in the way of the very top"; fails=$((fails + 1)); fi
home; sleep 3; other
S input swipe $X $Y $X $Y 1500; sleep 2
S input keyevent KEYCODE_BACK; sleep 1
other
has "holding it doesn't make it go away" "ty=APPLICATION_OVERLAY" "$(S dumpsys window windows | grep -A12 "$P")"

alive
say "--- Settings, its own app"
n=10
for page in Main Setup Home Background Modes Weather Rooms PhoneLook Feed PullDown QuietApps HidePanel Learned Calendar Plans PlanRules Tasks Voice VoiceLaunch ShakeCommands Accounts Gmail AiModel PrivateSpace About Backup Developer; do
  S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE $page > /dev/null; sleep 2
  shot "$n-settings-$page"; n=$((n + 1))
  has "$page opens" "SettingsActivity" "$(S dumpsys activity activities | grep -m1 topResumedActivity)"
done
has "it has its own place in Recents" "$P.settings" "$(S dumpsys activity recents | grep -E "affinity|Recent #")"
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE PhoneLook > /dev/null; sleep 2
has "it knows the command has been run" "Your laptop" "$(texts)"

say "--- Plans, notes, and what opens up on Home"
S pm grant $P android.permission.READ_CALENDAR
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
say "--- the Apps room"
home; sleep 3
S input swipe $((W * 8 / 10)) $((H * 8 / 10)) $((W * 2 / 10)) $((H * 3 / 10)) 250; sleep 5
shot 40-apps-room
has "the empty Apps room fills itself" "f|" "$(S cat $D/shared_prefs/env_settings.xml)"
S appops set $P GET_USAGE_STATS allow
home; sleep 3
S input swipe $((W * 8 / 10)) $((H * 8 / 10)) $((W * 2 / 10)) $((H * 3 / 10)) 250; sleep 4
shot 41-apps-room-by-use
has "and sorts itself once usage access is on" 'by_use" value="true"' "$(S cat $D/shared_prefs/apps_room.xml)"
home

alive
say "--- zoomed out, moving a room"
# Two fingers need the touchscreen itself: each line is "slot x y" in 1/1000 of the screen, "slot up" or "wait seconds".
cat > "$OUT/touch.sh" <<'T'
dev=$(getevent -pl 2>/dev/null | awk '/add device/ {d=$NF} /virtio_input_multi_touch_1"/ {print d; exit}')
max=$(getevent -p $dev | grep -m1 -oE "0035.*max [0-9]+" | grep -oE "[0-9]+$")
e() { sendevent $dev $1 $2 $3; }
down=0
while read -r a b c; do
  [ "$a" = wait ] && { sleep $b; continue; }
  e 3 47 $a
  if [ "$b" = up ]; then e 3 57 4294967295; down=$((down - 1)); [ $down = 0 ] && e 1 330 0
  else
    eval "on=\$on$a"
    [ "$on" = 1 ] || { e 3 57 $((a + 1)); down=$((down + 1)); [ $down = 1 ] && e 1 330 1; }
    e 3 53 $((b * max / 1000)); e 3 54 $((c * max / 1000)); e 3 58 50
  fi
  [ "$b" = up ] && eval "on$a=0" || eval "on$a=1"
  e 0 0 0
done
T
adb push "$OUT/touch.sh" /data/local/tmp/touch.sh > /dev/null
touch_() { adb shell sh /data/local/tmp/touch.sh; }
home; sleep 2
adb shell getevent -pl 2>/dev/null | grep -A1 "add device" | grep name | head -20 > "$OUT/touchscreens.txt"
{ for i in 0 1 2 3 4 5 6 7 8 9 10; do echo "0 $((200 + i * 25)) $((350 + i * 13))"; echo "1 $((800 - i * 25)) $((650 - i * 13))"; done; echo "0 up"; echo "1 up"; } | touch_
sleep 2; shot 50-zoomed-out
layout() { S cat $D/shared_prefs/env_settings.xml | grep -o 'name="room_layout">[^<]*' | sed 's/.*>//'; }
was=$(layout)
# Hold To-do (left of Home) and carry it to where Feedback is (right of Home): they should swap.
{ echo "0 230 460"; echo "wait 0.9"; for i in 1 2 3 4 5 6 7 8 9 10; do echo "0 $((230 + i * 43)) 460"; done; echo "wait 6"; echo "0 up"; } | touch_ &
sleep 1; for i in 1 2 3 4; do shot 51-moving-$i; done; wait
for i in 1 2; do shot 52-let-go-$i; done
sleep 2; shot 53-moved
say "rooms were $was"; say "rooms are  $(layout)"
case "$(layout)" in *Music*|*Weather*|*Calendar*) say "FAIL  a room that's gone is still on the map"; fails=$((fails + 1)) ;; *) say "ok    rooms that are gone left the map" ;; esac
case "$(layout)" in *Todo:1,0*) say "ok    a room can be moved while zoomed out" ;; *) say "FAIL  the room didn't move"; fails=$((fails + 1)) ;; esac
home; sleep 2

alive
say "--- Wind-down, while you're in another app"
other
check "not gray at noon" "null" "$(gray)"
S date 121522592026.55 > /dev/null; S am broadcast -a android.intent.action.TIME_SET > /dev/null
check "gray at 11 PM" "1" "$(until_is 90 1 gray)"
check "with no color" "0" "$(S settings get secure accessibility_display_daltonizer)"
S date 121605592026.55 > /dev/null; S am broadcast -a android.intent.action.TIME_SET > /dev/null
# Something on the calendar for the Morning card: a class at 9:30 and homework due at 11 PM.
as="caller_is_syncadapter=true&account_name=test&account_type=LOCAL"
S "content insert --uri 'content://com.android.calendar/calendars?$as' --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:Test --bind calendar_displayName:s:Test --bind calendar_color:i:255 --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:1 --bind sync_events:i:1"
cal=$(S content query --uri content://com.android.calendar/calendars --projection _id | tail -1 | grep -oE "_id=[0-9]+" | cut -d= -f2)
event() { # title, start, minutes
  local at=$(($(TZ=America/Chicago date -d "2026-12-16 $2" +%s) * 1000))
  S "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$cal --bind title:s:'$1' --bind dtstart:l:$at --bind dtend:l:$((at + $3 * 60000)) --bind eventTimezone:s:America/Chicago"
}
event "Physics lecture" 09:30 50; event "Homework 9 due" 23:00 0
check "back in color at 6 AM" "null" "$(until_is 90 null gray)"
home; sleep 5; shot 60-morning
morning=$(texts)
has "Morning is on" "Morning" "$morning"
has "with today's calendar" "Physics lecture" "$morning"
has "and the weather" "°" "$morning"

alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) say "FAIL  something crashed (crash.txt)"; fails=$((fails + 1)) ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
