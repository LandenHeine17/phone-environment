#!/bin/bash
# The camera challenges, with pretend webcams showing a QR code (back) and people doing push-ups (front).
# Usage: camera-test.sh old.apk new.apk out-folder, after camera-setup.sh and with the emulator using webcam0 and webcam1
set -u
. "$(dirname "$0")/alarm-lib.sh"
show() { # which camera (front|back), ffmpeg input options...
  local dev=0; [ "$1" = back ] && dev=1; kill "$(cat cam/$1.pid)" 2>/dev/null; sleep 0.5; local w=$1; shift
  nohup ffmpeg -loglevel error -re "$@" -an -f v4l2 /dev/video$dev > cam/$w.log 2>&1 < /dev/null & echo $! > cam/$w.pid; sleep 1
}
FIT="scale=640:480:force_original_aspect_ratio=decrease,pad=640:480:-1:-1,format=yuyv422,fps=15"
for f in cam/sheet-*.png; do cp "$f" "$OUT/big-$(basename "$f")"; done
say "--- set up"
setup
S pm grant $P android.permission.CAMERA
S setprop log.tag.EnvArms DEBUG
clock 122921002026.00
print=$(printf 'phone-env test code' | sha256sum | cut -d' ' -f1)

say "--- a code"
S am force-stop $P; clock 122906592026.40
alarms '[{"id":1,"hour":7,"minute":0,"on":true,"days":[2],"ramp":0,"challenges":[{"kind":"Scan","level":1,"count":1,"code":1}]}]' "[{\"id\":1,\"name\":\"Shampoo\",\"print\":\"$print\"}]"
show back -loop 1 -framerate 10 -i cam/other.png -vf "scale=360:360,pad=640:480:140:60:gray,format=yuyv422"
S locksettings set-pin 1234 > /dev/null; S input keyevent KEYCODE_SLEEP
check "it rings" playing "$(until_is 40 playing sound)"; sleep 3
tap "Start the challenge"; sleep 6; shot 01-scan-other
check "another code doesn't turn it off" playing "$(sound)"
show back -loop 1 -framerate 10 -i cam/qr.png -vf "scale=360:360,pad=640:480:140:60:gray,format=yuyv422"
check "the saved one does, on the lock screen" quiet "$(until_is 30 quiet sound)"
[ "$(sound)" = playing ] && shot 02-scan-left
S input keyevent KEYCODE_WAKEUP; S wm dismiss-keyguard; sleep 1; S input text 1234; S input keyevent KEYCODE_ENTER; sleep 3; S locksettings clear --old 1234 > /dev/null; home

say "--- saving a code"
S am start -n $P/.alarms.AlarmEditActivity > /dev/null; sleep 4
S input swipe $((W / 2)) $((H * 70 / 100)) $((W / 2)) $((H * 40 / 100)) 300; sleep 1
tap "Add a challenge"; tap "Scan a code"; tap "Scan"; sleep 7; shot 03-code-found
has "it asks what the code is" "What is it?" "$(texts)"
S input text "Shampoo"; tap "Use this one"; sleep 1; shot 04-code-picked
has "and picks it" "Shampoo" "$(texts)"
S am force-stop $P

say "--- push-ups"
counted() { # name, seconds, ffmpeg options: what the counter says after watching
  S am force-stop $P; clock 122906592026.50
  alarms '[{"id":1,"hour":7,"minute":0,"on":true,"days":[2],"ramp":0,"vibrate":false,"challenges":[{"kind":"PushUps","level":1,"count":50}]}]'
  until_is 40 playing sound > /dev/null; sleep 2; S logcat -c
  local name=$1 secs=$2; shift 2
  tap "Start the challenge"; show front "$@"; sleep $((secs / 2)); shot "big-push-$name"; sleep $((secs - secs / 2)); shot "push-$name-end"
  local n; n=$(adb logcat -d -s EnvAlarms | tr -d '\r' | grep -oE "push-up [0-9]+" | tail -1 | grep -oE "[0-9]+")
  local seen; seen=$(adb logcat -d -s EnvArms | grep -c "arms ")
  say "      $name: ${n:-0} counted, $seen pictures looked at in $secs s"
  adb logcat -d -s EnvArms | tr -d '\r' | grep -oE "arms .*" > "$OUT/arms-$name.txt"
  gzip -c "$OUT/arms-$name.txt" | base64 -w0 | sed "s/^/ARMS $name /"; echo
}
counted hrp 90 -ss 20 -i cam/hrp.webm -vf "$FIT"
counted tpush 80 -i cam/tpush.webm -vf "$FIT"
counted kettle 60 -stream_loop -1 -i cam/kettle.webm -vf "$FIT"
counted seals 60 -stream_loop -1 -i cam/seals.ogv -vf "$FIT"
counted loop 40 -stream_loop -1 -i cam/loop.gif -vf "$FIT"
S am force-stop $P
finish
