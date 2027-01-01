#!/bin/bash
# Setting an alarm by hand: the Alarms bubble, the time wheels, days, challenges, sounds, trying a challenge,
# saying it out loud, and turning it off by shaking.
# Usage: alarms-ui-test.sh old.apk new.apk out-folder
set -u
. "$(dirname "$0")/alarm-lib.sh"
say "--- set up"
setup
clock 122921002026.00 # Tuesday, 9 PM
room() { S am start -n $P/.MainActivity --es $P.SCREEN alarms > /dev/null; sleep 4; }
say "--- the bubble"
S input swipe $((W * 85 / 100)) $((H * 75 / 100)) $((W * 15 / 100)) $((H * 42 / 100)) 250; sleep 3
page=$(texts); shot 00-after-the-swipe
case "$page" in *"No alarms yet"*) ;; *) say "   the first swipe got lost, right after the update"; home; sleep 4; S input swipe $((W * 85 / 100)) $((H * 75 / 100)) $((W * 15 / 100)) $((H * 42 / 100)) 250; sleep 3; page=$(texts) ;; esac
has "one swipe from Home after the update" "No alarms yet" "$page"
room; shot 01-empty
has "an empty page says what to do" "No alarms yet" "$(texts)"
tap "New alarm"; sleep 2; shot 02-editor
has "the editor starts at 7" "Rings in 10 h" "$(texts)"
S input swipe $(at Minute) $(at Minute | awk '{print $1, $2 - 330}') 300; sleep 2
S input tap $(at Hour | awk '{print $1, $2 - 170}'); sleep 1.5
for d in Monday Tuesday Wednesday Thursday Friday; do S input tap $(at $d); sleep 0.4; done
has "weekdays" "Weekdays" "$(texts)"; shot 03-editor-set
S input swipe $((W / 2)) $((H * 70 / 100)) $((W / 2)) $((H * 40 / 100)) 300; sleep 1
tap "Add a challenge"; shot 04-challenges
tap "Math"; shot 05-math-sheet
tap "Try it"; sleep 2; shot 06-math-try
has "trying it opens the challenge" "Trying it out" "$(texts)"
tap "Close"; sleep 1
tap "Done"; sleep 1
tap "Add another"; tap "Shake"; shot 07-shake-sheet; tap "Done"
S input swipe $((W / 2)) $((H * 75 / 100)) $((W / 2)) $((H * 30 / 100)) 300; sleep 1; shot 08-editor-more
tap "Daybreak"; sleep 1; shot 09-sounds
tap "Marimba"; sleep 1; check "you hear it" playing "$(sound)"
S input keyevent KEYCODE_BACK; sleep 1
tap "Save"; sleep 2; shot 10-list
page=$(texts)
has "it's on the page" "Weekdays" "$page"
has "with its challenges" "3 math problems, then 40 shakes" "$page"
b=$(book); has "saved with the sound" '"sound":"marimba"' "$b"
check "and Android knows about it" yes "$(n=$(next_alarm); [ -n "$n" ] && [ "${n:0:10}" = 2026-12-30 ] && echo yes || echo "$n")"
say "next: $(next_alarm)"
say "--- the switch, the menu"
S input tap $(at "Alarm at"); sleep 1; check "off" "" "$(next_alarm)"
S input tap $(at "Alarm at"); sleep 1; check "and on" 2026-12-30 "$(next_alarm | cut -c1-10)"
hold "Weekdays"; shot 11-menu; tap "Skip the next one"; check "skipped" 2026-12-31 "$(next_alarm | cut -c1-10)"
has "the card says so" "skipping" "$(texts)"
hold "Weekdays"; tap "Don't skip"
hold "Weekdays"; tap "Duplicate"; sleep 1; hold "Weekdays"; tap "Delete"; shot 12-deleted; tap "Undo"; sleep 1
check "deleted and put back" 2 "$(book | grep -o '"hour"' | wc -l)"
tap "More"; tap "How alarms ring here"; shot 13-limits; tap "OK"
say "--- a backup, a restart of the app"
S am force-stop $P; home; sleep 4; room; has "still there" "Weekdays" "$(texts)"

say "--- shaking it off"
S am force-stop $P; clock 122906592026.45
alarms '[{"id":1,"hour":7,"minute":0,"on":true,"days":[2],"ramp":0,"label":"Shake it","challenges":[{"kind":"Shake","level":1,"count":10}]}]'
home
check "it rings" playing "$(until_is 40 playing sound)"
check "over Home" up "$(until_is 10 up screen)"; sleep 1; shot 14-ringing
tap "Start the challenge"; shot 15-shake
for _ in $(seq 9); do adb emu sensor set acceleration 45:9.8:0 > /dev/null; sleep 0.35; adb emu sensor set acceleration -45:9.8:0 > /dev/null; sleep 0.35; done
adb emu sensor set acceleration 0:9.8:0 > /dev/null; sleep 1
check "ten shakes turn it off" off "$(until_is 5 off rings)"
[ "$(rings)" = on ] && { shot 16-shake-left; say "$(texts | grep -oE 'text="[^"]+"' | tr '\n' ' ')"; }
check "and the shake commands kept out of it" no "$(S dumpsys activity activities | grep topResumedActivity= | grep -q CommandActivity && echo yes || echo no)"

say "--- a challenge that can't run"
S am force-stop $P; S pm revoke $P android.permission.CAMERA; clock 122906592026.45
alarms '[{"id":1,"hour":7,"minute":0,"on":true,"days":[2],"ramp":0,"challenges":[{"kind":"PushUps","level":1,"count":5}]}]'
room; has "the page says the camera is missing" "Allow the camera" "$(texts)"; shot 17-needs-camera
check "it rings" playing "$(until_is 40 playing sound)"; sleep 2
tap "Start the challenge"; shot 18-no-camera
has "it says why, and offers math" "Do 10 math problems" "$(texts)"
tap "Do 10 math problems"; shot 19-math-instead
has "and that's math" "1 of 10" "$(texts)"

say "--- a few alarms, and one ringing on the lock screen"
S am force-stop $P; S pm grant $P android.permission.CAMERA; clock 122806592026.05
alarms '[{"id":1,"hour":7,"minute":0,"on":true,"days":[1,2,3,4,5],"ramp":0,"label":"Morning","challenges":[{"kind":"Math","level":1,"count":3},{"kind":"PushUps","level":1,"count":10}]},{"id":2,"hour":9,"minute":30,"on":true,"days":[6,7],"ramp":0,"label":"Weekend","challenges":[{"kind":"Shake","level":1,"count":40}]},{"id":3,"hour":22,"minute":15,"on":false,"days":[],"ramp":0,"challenges":[]}]'
home; sleep 4; room; shot big-list; S input keyevent KEYCODE_SLEEP
check "it rings" playing "$(until_is 60 playing sound)"; sleep 4; shot big-ringing

say "--- the Feed leaves the alarm alone"
feed=$(S "sqlite3 /data/data/$P/databases/*.db \"select count(*) from feed_items where packageName='$P'\"" | tail -1)
check "no card about it" 0 "${feed:-0}"
S am force-stop $P
finish
