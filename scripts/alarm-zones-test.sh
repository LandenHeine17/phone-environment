#!/bin/bash
# Flying around: an alarm stays at the time on the clock, wherever the phone thinks it is.
# Usage: alarm-zones-test.sh old.apk new.apk out-folder
set -u
. "$(dirname "$0")/alarm-lib.sh"
say "--- set up"
setup
clock 123001002026.00
alarms '[{"id":1,"hour":7,"minute":0,"on":true,"ramp":0,"days":[1,2,3,4,5,6,7]}]'
check "7 in Denver" "2026-12-30 07:00:00" "$(until_is 60 "2026-12-30 07:00:00" next_alarm)"
for z in America/Chicago America/New_York America/Denver America/Los_Angeles America/Chicago America/Denver; do
  S cmd alarm set-timezone $z > /dev/null; sleep 0.5; from=$SECONDS
  want="2026-12-30 07:00:00"
  check "7 in $z" "$want" "$(until_is 60 "$want" next_alarm)"; say "      after $((SECONDS - from)) s"
done
clock 123006302026.00; S cmd alarm set-timezone America/Chicago > /dev/null; sleep 5
check "landing after 7 with one that hasn't rung: it rings when it was going to" "2026-12-30 08:00:00" "$(next_alarm)"
adb logcat -d -s EnvAlarms | tr -d '\r' | grep "planning again" | tail -12
finish
