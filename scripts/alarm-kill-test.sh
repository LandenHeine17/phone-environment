#!/bin/bash
# Android may end the process alarms ring in at any moment. Ends it in every state an alarm can be in, by hand
# and by really running the phone out of memory, and times how long the alarm is gone.
# Usage: alarm-kill-test.sh old.apk new.apk out-folder
set -u
. "$(dirname "$0")/alarm-lib.sh"
MATH='{"kind":"Math","level":0,"count":2}'
one() { echo "[{\"id\":1,\"hour\":7,\"minute\":0,\"on\":true,\"days\":[1,2,3,4,5,6,7],\"ramp\":0,\"vibrate\":true,\"snooze\":5,\"snoozes\":3,\"label\":\"Kill\",\"challenges\":$1}]"; }
pid() { S pidof $P:alarm; }
alive_or_not() { [ -n "$(pid)" ] && echo there || echo gone; }
adj() { local p; p=$(pid); [ -n "$p" ] && S cat "/proc/$p/oom_score_adj" || echo none; }
ms() { date +%s%3N; }
end_it() { S "kill -9 \$(pidof $P:alarm)"; sleep 0.3; }
# How many seconds until it makes a sound, at most $1.
seconds() { local t; t=$(ms); while [ $(($(ms) - t)) -lt $(($1 * 1000)) ]; do [ "$(sound)" = playing ] && { echo $((($(ms) - t + 500) / 1000)); return; }; done; echo never; }
within() { # what, most seconds, got
  if [ "$3" != never ] && [ "$3" -le "$2" ]; then ok "$1: $3 s"; else bad "$1: $3 (at most $2 s)"; fi; }
late() { book | grep -oE '"lastLate":[0-9]+' | cut -d: -f2; }
# What Android wrote down about the last time it ended: why, and what the process was doing ("importance", 400 is idle).
exits() { S dumpsys activity exit-info $P; }
last_exit() { exits | tr -d '\n' | sed 's/ApplicationExitInfo #/\n&/g' | grep -F "process=$P:alarm" | head -1 | grep -oE "reason=[0-9]+ \([^)]*\)|importance=[0-9]+|subreason=[0-9]+ \([^)]*\)|description=.*state" | tr '\n' ' '; }

# Runs the phone out of memory: fills it with data that can't be squeezed until $1 says stop (or it's nearly full).
SQ=/data/local/tmp/sq
free_mb() { S cat /proc/meminfo | awk '/MemAvailable/{print int($2/1024)}'; }
squeeze() {
  before=$(killed)
  S "mkdir -p $SQ; mount -t tmpfs -o size=7G tmpfs $SQ"
  local i; for i in $(seq 1 70); do
    "$@" && break
    [ "$(free_mb)" -lt 120 ] && { sleep 2; [ "$(free_mb)" -lt 120 ] && break; }
    S "dd if=/dev/urandom of=$SQ/$i bs=1048576 count=96" > /dev/null
  done
  say "   filled $((i * 96)) MB, $(free_mb) MB left, Android ended $(killed) processes for memory so far"
}
let_go() { S "umount $SQ" > /dev/null; sleep 3; }
killed() { adb logcat -d -b all | grep -cE "lowmemorykiller.*Kill '"; }
idle_gone() { [ -z "$(pid)" ]; }

nobody() { false; }
# The ordinary shortage: Android has ended a dozen idle apps, or it's getting tight.
others_gone() { [ $(($(killed) - before)) -ge 12 ] || [ "$(free_mb)" -lt 500 ]; }
# After filling everything, with it still full: it's the same one, or a new one rings soon.
still() { # its process before, what
  local t; if [ "$(pid)" = "$1" ]; then ok "$2: the same process is still at it"; else
    adb logcat -d -b all | grep -E "Kill '$P:alarm" | tail -1 | cut -c1-260; say "   Android's note: $(last_exit)"
    # Our filling belongs to no app, so Android can't get it back by ending one and ends everything there is,
    # what's in front of you too. Nothing can ring then, so this only says what happened.
    say "   $2: even this was ended. While it stays full it rings again after (s): $(seconds 30)"
  fi
  let_go; within "$2: and it's there when there's room again" 20 "$(seconds_any 30)"
}
# Android 17 silences sounds it thinks come from the background, without saying so.
audible() { check "and Android lets it be heard" none "$(until_is 6 none heard)"; }
heard() { S dumpsys audio | grep -E "AudioPlaybackConfiguration.*state:started" | grep USAGE_ALARM | grep -oE "mutedState:[a-zA-Z]+" | head -1 | cut -d: -f2 | grep . || echo nothing; }
# Like seconds, but a process that is silent for a challenge counts as well.
seconds_any() { local t; t=$(ms); while [ $(($(ms) - t)) -lt $(($1 * 1000)) ]; do [ -n "$(pid)" ] && [ "$(rings)" = on ] && { echo $((($(ms) - t + 500) / 1000)); return; }; done; echo never; }

say "--- set up"
setup
adb logcat -G 16M
say "   Android $(S getprop ro.build.version.release), API $(S getprop ro.build.version.sdk_full) $(S getprop ro.build.version.sdk), $(S cat /proc/meminfo | awk '/MemTotal/{print int($2/1024)}') MB"
S dumpsys audio | grep -i harden | head -5 | while read -r l; do say "   audio: $l"; done

say "--- nothing ringing"
clock 123006502026.00; alarms "$(one "[]")"; sleep 6
say "   $(alive_or_not), at level $(adj)"
a=$(adj); has "idle: Android may end it any time" yes "$([ "$a" = none ] || [ "$a" -ge 900 ] && echo yes || echo "$a")"
squeeze idle_gone; check "the phone runs out of memory: it's ended" gone "$(alive_or_not)"
adb logcat -d -b all | grep -E "lowmemorykiller.*Kill '$P" | tail -3 | cut -c1-200
say "   Android's note: $(last_exit)"
let_go; sleep 10; check "nothing starts it again by itself" gone "$(alive_or_not)"
# A clock change is one of the things that do.
clock 123006592026.30; sleep 2; say "   after the clock was set: $(alive_or_not)"
end_it; check "ended again, 25 seconds before the alarm" gone "$(alive_or_not)"
sleep 20; within "it rings on time" 15 "$(seconds 40)"; audible; say "   the alarm started $(late) ms after its time"

say "--- while it rings"
say "   level $(adj), $(S dumpsys activity processes $P | grep -A40 "$P:alarm" | grep -oE "curProcState=[0-9]+|procState=[0-9A-Z]+" | head -1)"
was=$(pid); squeeze others_gone; check "the phone is short of memory and ends what's idle: this rings on" "$was playing" "$(pid) $(sound)"; let_go
was=$(pid); squeeze nobody; still "$was" "everything is full"; sleep 8
for n in 1 2 3 4; do end_it; within "ended by force, time $n: it rings again" 20 "$(seconds 70)"; audible; sleep 4; done
say "   Android's note: $(last_exit)"
check "its screen is up" up "$(until_is 15 up screen)"

say "--- during a snooze"
tap "Snooze"; check "snoozed" "off quiet" "$(rings) $(until_is 5 quiet sound)"; sleep 8; say "   level $(adj)"
squeeze idle_gone; say "   out of memory: $(alive_or_not)"; say "   Android's note: $(last_exit)"; let_go
until=$(book | grep -oE '"until":[0-9]+' | head -1 | cut -d: -f2); clock "$(S "date -d @$((until / 1000 - 30)) +%m%d%H%M%Y.%S")"; sleep 1
end_it; check "ended, half a minute before the snooze is over" gone "$(alive_or_not)"
left=$(( until / 1000 - $(S date +%s) )); sleep $((left > 0 ? left : 0)); within "it rings again when the snooze is over" 6 "$(seconds 60)"

say "--- between two rounds that nobody answers"
S am force-stop $P; clock 123006592026.50; alarms "$(one "[$MATH]")"; until_is 30 playing sound > /dev/null
clock 123007142026.50; check "its 15 minutes are over: a rest" "off quiet" "$(until_is 40 off rings) $(until_is 5 quiet sound)"
sleep 6; say "   level $(adj)"
until=$(book | grep -oE '"until":[0-9]+' | head -1 | cut -d: -f2); clock "$(S "date -d @$((until / 1000 - 30)) +%m%d%H%M%Y.%S")"; sleep 1
end_it; check "ended, half a minute before the next round" gone "$(alive_or_not)"
left=$(( until / 1000 - $(S date +%s) )); sleep $((left > 0 ? left : 0)); within "it rings again for the next round" 6 "$(seconds 60)"

say "--- silent, in the middle of a challenge"
until_is 10 up screen > /dev/null; sleep 2; tap "Start the challenge"; check "silent" quiet "$(until_is 3 quiet sound)"; say "   level $(adj)"
was=$(pid); squeeze nobody; still "$was" "everything is full"
[ "$(sound)" = playing ] && { S input tap $((W / 2)) $((H / 5)); sleep 1; }
end_it; within "ended by force: it rings" 20 "$(seconds 70)"; audible; check "and its screen is back" up "$(until_is 15 up screen)"

say "--- asleep, and without any of the extra permissions"
S am force-stop $P; S dumpsys deviceidle whitelist -$P > /dev/null; S appops set $P SYSTEM_ALERT_WINDOW ignore; S locksettings set-pin 1234 > /dev/null
S cmd notification disallow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
clock 123006592026.20; alarms "$(one "[]")"
S dumpsys battery unplug; S input keyevent KEYCODE_SLEEP; sleep 2; say "   $(S dumpsys deviceidle force-idle | head -1)"; end_it
check "ended, asleep" gone "$(alive_or_not)"; within "it rings on time" 50 "$(seconds 70)"; say "   the alarm started $(late) ms after its time"
S input keyevent KEYCODE_SLEEP; sleep 1; S dumpsys deviceidle force-idle > /dev/null
for n in 1 2 3; do end_it; within "ended while it rings with the screen off, time $n" 20 "$(seconds 90)"; audible; sleep 3; done
say "   screen $(awake), $(S dumpsys deviceidle get deep)"
S dumpsys deviceidle unforce > /dev/null; S dumpsys battery reset; S dumpsys deviceidle whitelist +$P > /dev/null; S appops set $P SYSTEM_ALERT_WINDOW allow
S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null; unlock

say "--- the next one comes in while the phone is out of memory"
S am force-stop $P; clock 123006502026.00; alarms "$(one "[]")"; sleep 3
squeeze idle_gone; say "   $(alive_or_not)"
clock 123006592026.45; sleep 1; end_it; within "it rings" 20 "$(seconds 40)"; say "   the alarm started $(late) ms after its time"; let_go
# Only this alarm is counted in the book below: the earlier parts each began with a new one.
sleep 3; end_it; within "ended while it rings, with room again" 20 "$(seconds 60)"; audible

say "--- what Android keeps of all this"
say "   $(exits | grep -c "ApplicationExitInfo #") ends kept for the whole app, $(exits | grep -c "process=$P:alarm") of this process"
until_is 10 up screen > /dev/null; sleep 2; tap "Turn off"; check "turned off" off "$(until_is 6 off rings)"; home
# Android sorts its notes by the clock, which this test turned back several times: now it's later than all of them.
clock 123009002026.00; sleep 2
squeeze idle_gone; say "   idle again and ended: $(alive_or_not), $(last_exit)"; let_go; home
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Main > /dev/null; sleep 4; tap "Share status"; sleep 5
report=$(texts | grep -oE "(ended by Android|ended while it was ringing|put away while idle|Android's notes|Android&apos;s notes)[^&\"]*"); echo "$report" | while read -r l; do say "   $l"; done
has "Share status: ended while idle is called normal" "normal (alarms start again by themselves): alarms" "$report"
say "   the book says $(book | grep -oE '"(rang|cutOff)":[0-9]+' | tr '\n' ' ')"
has "and the one time it was ended while ringing is counted" "started again: once" "$report"
adb logcat -d | grep -E "AudioHardening|ForegroundServiceStartNotAllowed|couldn't (go|start)" | grep -iE "$P|EnvAlarms|harden" | tail -8 | cut -c1-220
adb logcat -d -s EnvAlarms | tr -d '\r' | tail -50 | cut -c7-110
finish
