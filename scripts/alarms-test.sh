#!/bin/bash
# Does an alarm ring, whatever the phone is doing? Locked, asleep, on silent, with Home killed, its own process
# killed, the app updated, the phone restarted and not unlocked yet, the clock and time zone changed, on a call.
# Usage: alarms-test.sh old.apk new.apk out-folder
set -u
. "$(dirname "$0")/alarm-lib.sh"
one() { echo "{\"id\":$1,\"hour\":$2,\"minute\":$3,\"on\":true,\"ramp\":0,\"volume\":80,\"onceDay\":${4:-0},\"days\":${5:-[1,2,3,4,5,6,7]},\"label\":\"${6:-Test}\",\"challenges\":${7:-[]},\"snooze\":5,\"snoozes\":3}"; }
MATH='[{"kind":"Math","level":0,"count":1}]'
say "--- set up"
setup
S cmd media_session volume --stream 4 --set 3 > /dev/null
S locksettings set-pin 1234 > /dev/null
clock 123006552026.00

say "--- locked, asleep in Doze, on silent, Do Not Disturb with alarms allowed, Home's process killed"
alarms "[$(one 1 7 0 0 '[1,2,3,4,5,6,7]' Locked "$MATH")]"
check "Android knows about it" "2026-12-30 07:00:00" "$(next_alarm)"
S cmd notification set_dnd priority > /dev/null
S cmd audio set-ringer-mode SILENT > /dev/null
S input keyevent KEYCODE_SLEEP; sleep 2
S dumpsys battery unplug > /dev/null
S dumpsys deviceidle force-idle > /dev/null
S "kill -9 \$(pidof $P)" ; sleep 1
clock 123006592026.50
check "nothing yet at 6:59" quiet "$(sound)"
check "it sounds" playing "$(until_is 20 playing sound)"
check "its screen is up" up "$(until_is 8 up screen)"
check "and the display is on" Awake "$(awake)"
check "the phone is still locked under it" true "$(locked)"
check "alarm volume is what the alarm asks for" yes "$([ "$(volume)" -ge 5 ] && echo yes || echo "$(volume)")"
sleep 2; shot 01-ringing-locked
check "the next one is set already" "2026-12-31 07:00:00" "$(next_alarm)"

say "--- things you'd try"
S input keyevent KEYCODE_BACK; sleep 1; check "Back doesn't end it" "playing up" "$(sound) $(screen)"
S input keyevent KEYCODE_HOME; sleep 4; check "Home doesn't either" "playing up" "$(sound) $(until_is 6 up screen)"
for _ in 1 2 3 4 5 6 7 8; do S input keyevent KEYCODE_VOLUME_DOWN; done
S cmd media_session volume --stream 4 --set 1 > /dev/null; sleep 2
check "turned down it goes back up" yes "$([ "$(volume)" -ge 5 ] && echo yes || echo "$(volume)")"
S input keyevent KEYCODE_POWER; sleep 3; check "screen off: still sounds" playing "$(sound)"
S input keyevent KEYCODE_WAKEUP; sleep 2; check "screen on: it's there" up "$(until_is 5 up screen)"
tap "Emergency call"; sleep 2; shot 02-emergency
check "the emergency dialer opens over it" yes "$(S dumpsys activity activities | grep -E topResumedActivity= | grep -qi emergency && echo yes || S dumpsys activity activities | grep -E topResumedActivity=)"
S input keyevent KEYCODE_BACK; sleep 1; check "and coming back it's still there" up "$(until_is 8 up screen)"

say "--- its process is killed while it rings"
S "kill -9 \$(pidof $P:alarm)"; sleep 1
check "it starts again" playing "$(until_is 60 playing sound)"
check "with its screen" up "$(until_is 10 up screen)"

say "--- the app is updated while it rings"
adb install -r "$NEW" > /dev/null 2>&1
check "it carries on after the update" playing "$(until_is 60 playing sound)"
check "with its screen" up "$(until_is 10 up screen)"

say "--- math turns it off"
solve() { # answers whatever is on the screen; $1 = wrong first
  local q a k; q=$(texts | grep -oE 'text="[0-9]+ [+×][^"]*="' | head -1 | sed 's/text="//; s/ ="//')
  a=$(python3 -c "print(eval('''$q'''.replace('×','*')))" 2>/dev/null); [ -z "$a" ] && { bad "no problem on the screen"; return; }
  [ "${1:-}" = wrong ] && a=$((a + 1))
  local page; page=$(texts); for k in $(echo "$a" | grep -o .); do S input tap $(echo "$page" | python3 -c "
import re,sys
n=[m for m in re.findall(r'<node [^>]*>',sys.stdin.read()) if ' text=\"$k\"' in m][-1]
a,b,c,d=map(int,re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n).groups());print((a+c)//2,(b+d)//2)"); sleep 0.4; done
  S input tap $(at Check "$page"); sleep 2
}
tap "Start the challenge"; shot 03-math
solve wrong; check "a wrong answer doesn't turn it off" playing "$(sound)"; sleep 1
solve; check "the right one does" quiet "$(until_is 5 quiet sound)"
check "the screen goes away" no "$(until_is 5 no screen)"
check "the phone's own alarm volume is back" 3 "$(volume)"
sleep 1; shot 04-after

say "--- restarted, and nobody has unlocked it"
S cmd notification set_dnd off > /dev/null; S dumpsys battery reset > /dev/null; S dumpsys deviceidle unforce > /dev/null
S settings put global auto_time 1 > /dev/null; clock "$(TZ=America/Denver date +%m%d%H%M%Y.%S)"
then=$(TZ=America/Denver date -d '+3 minutes 30 seconds' +'%-H %-M')
alarms "[$(one 1 ${then% *} ${then#* } 0 '[1,2,3,4,5,6,7]' 'After a restart' '[{"kind":"PushUps","level":1,"count":5}]')]"
S settings put global auto_time 0 > /dev/null
adb reboot; sleep 5; adb wait-for-device
for _ in $(seq 60); do [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
adb root > /dev/null; sleep 2; adb wait-for-device
check "it hasn't been unlocked" RUNNING_LOCKED "$(S am get-started-user-state 0)"
want="$(TZ=America/Denver date +%Y-%m-%d) $(printf '%02d:%02d:00' ${then% *} ${then#* })"
check "Android was asked again" "$want" "$(until_is 60 "$want" next_alarm)"
say "waiting for $then, it's $(S date +%H:%M:%S)"
check "it rings" playing "$(until_is 200 playing sound)"
check "with its screen" up "$(until_is 10 up screen)"
sleep 2
case "$(texts)" in *"isn't responding"*|*"isn&apos;t responding"*) say "(this phone's own screen was slow to start: Wait)"; tap "Wait"; sleep 3 ;; esac
shot 05-before-first-unlock
check "still not unlocked" RUNNING_LOCKED "$(S am get-started-user-state 0)"
tap "Start the challenge"; shot 06-camera-not-yet
has "the camera can't run yet, so it offers math" "math problems" "$(texts)"
S am force-stop $P

say "--- the clock and the time zone"
S input keyevent KEYCODE_WAKEUP; S wm dismiss-keyguard; sleep 1; S input text 1234; S input keyevent KEYCODE_ENTER; sleep 6
S locksettings clear --old 1234 > /dev/null; home; sleep 4
clock 123004002026.00 # an hour east it's still before 7
alarms "[$(one 1 7 0)]"
until_is 120 "2026-12-30 07:00:00" next_alarm > /dev/null # Android is still telling every app about the restart
S cmd alarm set-timezone America/Chicago > /dev/null
check "in Chicago it's 7 there" "2026-12-30 07:00:00" "$(until_is 120 "2026-12-30 07:00:00" next_alarm)"
S cmd alarm set-timezone America/Denver > /dev/null; sleep 1
check "back home it's 7 here" "2026-12-30 07:00:00" "$(until_is 20 "2026-12-30 07:00:00" next_alarm)"
clock 123007202026.00; sleep 3
check "the clock jumps over it: it rings late" playing "$(until_is 10 playing sound)"

say "--- two at once, snooze"
S am force-stop $P; clock 123006592026.40
alarms "[$(one 1 7 0 0 '[1,2,3,4,5,6,7]' First),$(one 2 7 0 0 '[1,2,3,4,5,6,7]' Second)]"
check "it rings" playing "$(until_is 40 playing sound)"; sleep 3
check "its screen comes up in the middle of another app or Home" up "$(until_is 8 up screen)"
shot 07-two; page=$(texts)
has "and says there's another" "1 more alarm after this" "$page"
tap "Turn off"; sleep 1
check "the second one rings after the first" playing "$(sound)"; shot 08-second
tap "Snooze"; check "snooze is quiet" quiet "$(until_is 5 quiet sound)"
check "and set for 5 minutes" "$(S date -d "@$(( $(S date +%s) + 300 ))" +%H:%M)" "$(next_alarm | cut -c12-16)"
S cmd statusbar expand-notifications; sleep 2; shot 09-snoozed-note; has "a note says when it's back" "Rings again at" "$(texts)"; S cmd statusbar collapse
clock 123007052026.30
check "and it's back" playing "$(until_is 30 playing sound)"
tap "Turn off"; check "off" quiet "$(until_is 5 quiet sound)"

say "--- on a call, and Do Not Disturb that silences even alarms"
S am force-stop $P; clock 123006592026.40
alarms "[$(one 1 7 0)]"
adb emu gsm call 5551234 > /dev/null; sleep 4; S input keyevent KEYCODE_CALL; sleep 3
say "phone: $(S dumpsys audio | grep -oE 'mMode=[A-Z_]+|Audio mode:? *[A-Z_]+' | head -1)"
check "it rings during a call" playing "$(until_is 40 playing sound)"; sleep 3; shot 10-on-a-call
adb emu gsm cancel 5551234 > /dev/null; sleep 4
check "its screen is there after the call" up "$(until_is 10 up screen)"
tap "Turn off"; check "off" quiet "$(until_is 5 quiet sound)"
S am force-stop $P; clock 123006592026.45
S cmd notification set_dnd none > /dev/null
alarms "[$(one 1 7 0)]"
check "total silence: it still sounds" playing "$(until_is 40 playing sound)"
say "$(logged 'silenced on this phone')"
sleep 2; tap "Turn off"; S cmd notification set_dnd off > /dev/null

say "--- nobody there"
S am force-stop $P; clock 123006592026.50
alarms "[$(one 1 7 0)]"
check "it rings" playing "$(until_is 20 playing sound)"
clock 123007152026.30; sleep 3
check "after 15 minutes it rests" quiet "$(until_is 5 quiet sound)"
clock 123007202026.45
check "and rings again" playing "$(until_is 15 playing sound)"
S am force-stop $P
check "force stop ends it (Android's rule)" quiet "$(sound)"
home; sleep 9
check "and opening Phone Env brings it back" playing "$(until_is 15 playing sound)"
tap "Turn off"
finish
