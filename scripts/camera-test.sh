#!/bin/bash
# The camera challenges, with pretend webcams showing a QR code (back) and people doing push-ups (front).
# Usage: camera-test.sh old.apk new.apk out-folder, after camera-setup.sh and with the emulator using webcam0 and webcam1
set -u
. "$(dirname "$0")/alarm-lib.sh"
# The emulator doesn't say which webcam it takes for which camera, so both show the same. Held upright it only
# sees the left 360 of the 640 pixels, so that's where the picture goes.
FIT="scale=360:480:force_original_aspect_ratio=decrease,pad=360:480:-1:-1:gray,pad=640:480:0:0:black,format=yuyv422,fps=15,realtime"
show() { # ffmpeg input options, then optionally -vf something to do first
  local first=""; case "$*" in *" -vf "*) first="${*: -1},"; set -- "${@:1:$#-2}" ;; esac
  kill "$(cat cam/both.pid)" 2>/dev/null; sleep 0.5
  nohup ffmpeg -loglevel error "$@" -an -vf "$first$FIT" -f v4l2 /dev/video0 -an -vf "$first$FIT" -f v4l2 /dev/video1 > cam/both.log 2>&1 < /dev/null & echo $! > cam/both.pid; sleep 1
}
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
show -loop 1 -framerate 10 -i cam/other.png -vf "scale=300:300"
S locksettings set-pin 1234 > /dev/null; S input keyevent KEYCODE_SLEEP
check "it rings" playing "$(until_is 40 playing sound)"; sleep 3
tap "Start the challenge"; sleep 6; shot 01-scan-other
check "another code doesn't turn it off" playing "$(sound)"
show -loop 1 -framerate 10 -i cam/qr.png -vf "scale=300:300"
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
  tap "Start the challenge"; show "$@"; sleep $((secs / 2)); shot "big-push-$name"; sleep $((secs - secs / 2)); shot "push-$name-end"
  local n; n=$(adb logcat -d -s EnvAlarms | tr -d '\r' | grep -oE "push-up [0-9]+" | tail -1 | grep -oE "[0-9]+")
  local seen; seen=$(adb logcat -d -s EnvArms | grep -c "arms ")
  say "      $name: ${n:-0} counted, $seen pictures looked at in $secs s"
  adb logcat -d -s EnvArms | tr -d '\r' | grep -oE "arms .*" > "$OUT/arms-$name.txt"
  gzip -c "$OUT/arms-$name.txt" | base64 -w0 | sed "s/^/ARMS $name /"; echo
}
# This phone needs about 2 seconds for a picture, so the clips play slowly.
counted kettle 120 -stream_loop -1 -i cam/kettle.webm -vf "setpts=8*PTS"
counted seals 150 -ss 58 -t 12 -i cam/seals.ogv -vf "setpts=12*PTS"
S am force-stop $P
finish
