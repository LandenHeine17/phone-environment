#!/bin/bash
# An alarm is silent while you do its challenge, and comes back when nothing happens, when you leave the
# challenge or when its process ends. Usage: alarm-quiet-test.sh old.apk new.apk out-folder
set -u
. "$(dirname "$0")/alarm-lib.sh"
one() { echo "[{\"id\":1,\"hour\":7,\"minute\":0,\"on\":true,\"days\":[1,2,3,4,5,6,7],\"ramp\":0,\"vibrate\":true,\"snooze\":5,\"snoozes\":3,\"label\":\"$1\",\"challenges\":$2}]"; }
ring() { S am force-stop $P; clock 123006592026.50; alarms "$(one "$1" "$2")"; check "it rings" playing "$(until_is 30 playing sound)"; until_is 8 up screen > /dev/null; sleep 2; }
keep() { local n=$1; shift; for _ in $(seq "$n"); do [ "$(sound)" = quiet ] || { echo playing; return; }; sleep 1; done; echo quiet; }
buzzing() { S dumpsys vibrator_manager | grep -A3 -iE "mCurrentVibration|CurrentVibration" | grep -q "$P" && echo yes || echo no; }
MATH='{"kind":"Math","level":0,"count":2}'
say "--- set up"
setup

say "--- math, then shaking"
ring Morning "[$MATH,{\"kind\":\"Shake\",\"level\":1,\"count\":10}]"
say "      buzzing while it rings: $(buzzing)"; S dumpsys vibrator_manager | grep -iE "vibrating|current|$P|vibratorIds|capabilities" | cut -c1-260 | head -14
tap "Start the challenge"
check "silent as soon as the challenge is open" quiet "$(until_is 2 quiet sound)"
check "it doesn't buzz either" no "$(buzzing)"
check "and stays silent while you think" quiet "$(keep 20)"
solve wrong; check "also after a wrong answer" "quiet on" "$(sound) $(rings)"; sleep 1
solve; check "and on the next problem" "quiet on" "$(sound) $(rings)"
S input keyevent KEYCODE_BACK; check "out of the challenge: it rings" playing "$(until_is 3 playing sound)"
sleep 2; tap "Start the challenge"; check "back in: silent" quiet "$(until_is 2 quiet sound)"
S input keyevent KEYCODE_POWER; check "screen off: it rings" playing "$(until_is 4 playing sound)"
S input keyevent KEYCODE_WAKEUP; S wm dismiss-keyguard; sleep 2; until_is 6 up screen > /dev/null
S input tap $((W / 2)) $((H / 5)); check "screen on and a touch: silent" quiet "$(until_is 3 quiet sound)"
solve; solve
check "the second challenge is silent too" "quiet on" "$(until_is 3 quiet sound) $(rings)"; shot big-shake-next
has "and it's the shaking" "to go" "$(texts)"
check "nothing for 20 seconds: the sound is back" playing "$(until_is 40 playing sound)"; shot 01-sound-back
has "the screen says what helps" "goes quiet again" "$(texts)"
shakes() { for _ in $(seq "$1"); do adb emu sensor set acceleration 45:9.8:0 > /dev/null; sleep 0.35; adb emu sensor set acceleration -45:9.8:0 > /dev/null; sleep 0.35; done; }
shakes 2; check "going on makes it silent again" "quiet on" "$(until_is 3 quiet sound) $(rings)"
shakes 7; check "and then it's off" off "$(until_is 5 off rings)"; check "and quiet" quiet "$(sound)"

say "--- dozing off over math, near the end of its 15 minutes"
ring Doze "[$MATH]"
clock 123007142026.20
tap "Start the challenge"; check "silent" quiet "$(until_is 2 quiet sound)"
sleep 49; shot 02-still-there; say "      $(texts | grep -oE 'text="(Still|Keep going)[^"]*"')"
check "a minute of nothing: it rings" playing "$(until_is 40 playing sound)"
check "for a while longer, not just until 7:15" "playing on" "$(sleep 15; sound) $(rings)"
solve wrong; check "a key and it's silent" "quiet on" "$(until_is 2 quiet sound) $(rings)"; sleep 1
S "kill -9 \$(pidof $P:alarm)"; check "its process is killed while it's silent: it rings" playing "$(until_is 60 playing sound)"
until_is 10 up screen > /dev/null; sleep 2; tap "Start the challenge"; check "and the challenge works" quiet "$(until_is 3 quiet sound)"
S input keyevent KEYCODE_HOME; sleep 6; check "Home doesn't end it" "up on" "$(until_is 6 up screen) $(rings)"
[ "$(sound)" = playing ] && tap "Start the challenge"
solve; solve; check "off" off "$(until_is 5 off rings)"

say "--- a challenge that can't run"
S pm revoke $P android.permission.CAMERA
ring Code '[{"kind":"PushUps","level":1,"count":5}]'
tap "Start the challenge"; check "silent while you read why" quiet "$(until_is 3 quiet sound)"
check "but not for long" playing "$(until_is 45 playing sound)"
tap "Do 10 math problems"; check "silent for the 10 problems" "quiet on" "$(until_is 3 quiet sound) $(rings)"
for _ in 1 2 3; do solve; done; check "still" "quiet on" "$(sound) $(rings)"
S input keyevent KEYCODE_BACK; sleep 2; tap "Snooze"; check "snoozed: quiet" "quiet off" "$(until_is 4 quiet sound) $(rings)"

say "--- turning it off during the snooze, which ends in the middle"
S pm grant $P android.permission.CAMERA
ring Nap "[{\"kind\":\"Math\",\"level\":0,\"count\":3}]"; tap "Snooze"; sleep 2
S am start -n $P/.MainActivity --es $P.SCREEN alarms > /dev/null; sleep 5
tap "Nap"; sleep 1; tap "Start the challenge"; solve; shot 03-nap-math
clock 123007052026.30; sleep 5
check "it's ringing again, but silent, you're at it" "on quiet" "$(rings) $(sound)"; shot 04-nap-over
has "with what you'd done so far" "2 of 3" "$(texts)"
solve; solve; check "off" "off quiet" "$(until_is 5 off rings) $(sound)"
adb logcat -d -s EnvAlarms | tr -d '\r' | grep -E "silent|sound back" | tail -30 | cut -c7-80
finish
