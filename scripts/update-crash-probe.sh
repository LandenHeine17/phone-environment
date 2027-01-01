#!/bin/bash
# How often Home crashes at the moment an update goes in: the released build over itself, then the branch's over itself.
set -u
. "$(dirname "$0")/alarm-lib.sh"
crashes() { adb logcat -d -b crash | grep -c "FATAL EXCEPTION"; }
adb root > /dev/null; sleep 3; adb wait-for-device
adb install -g "$OLD" > /dev/null
S cmd role add-role-holder android.app.role.HOME $P > /dev/null; home; sleep 5
for which in "released $OLD" "branch $NEW"; do
  set -- $which; n=0
  for i in $(seq 10); do
    adb logcat -b crash -c; home; sleep 2; adb install -r "$2" > /dev/null || say "install failed"; sleep 7
    c=$(crashes); n=$((n + (c > 0))); [ "$c" -gt 0 ] && say "$1 $i: $(adb logcat -d -b crash | grep -E "Exception:|	at " | head -2 | cut -c50-220 | tr '\n' '|') Home after: $(S dumpsys activity activities | grep -m1 topResumedActivity= | grep -oE "$P[^ ]*")"
  done
  say "$1: $n of 10 updates"
done
adb logcat -d -b crash > "$OUT/crash.txt"; adb logcat -d | tail -50 > "$OUT/log.txt"
