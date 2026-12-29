#!/bin/bash
# Two pretend webcams for the emulator (front: /dev/video0, back: /dev/video1), so the camera challenges can be tried for real.
set -u
sudo apt-get update -qq > /dev/null
sudo apt-get install -y -qq v4l-utils ffmpeg qrencode 2>&1 | tail -1
for p in "linux-headers-$(uname -r)" "linux-modules-extra-$(uname -r)" v4l2loopback-dkms; do sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "$p" 2>&1 | tail -2; done
sudo modprobe videodev
if ! sudo modprobe v4l2loopback video_nr=0,1 card_label=front,back exclusive_caps=1,1; then
  tail -30 /var/lib/dkms/v4l2loopback/*/build/make.log 2>/dev/null
  # The packaged one may be older than the kernel: build the newest from its own repository.
  git clone -q --depth 1 https://github.com/v4l2loopback/v4l2loopback /tmp/loopback && make -C /tmp/loopback 2>&1 | tail -15
  sudo insmod /tmp/loopback/v4l2loopback.ko video_nr=0,1 card_label=front,back exclusive_caps=1,1 || { sudo dmesg | tail -5; exit 1; }
fi
sudo chmod 666 /dev/video0 /dev/video1
mkdir -p cam && cd cam
get() { curl -sSfL -A "phone-env-ci-test" -o "$1" "https://commons.wikimedia.org/wiki/Special:FilePath/$2" && ls -la "$1" || echo "couldn't get $2"; }
# Public domain (US military) and freely licensed clips from Wikimedia Commons, only for this test.
get tpush.webm "Conditioning_Drill-_Eight_Count_T_Push-Up.webm"
get hrp.webm "Army_Combat_Fitness_Test-_Hand-Release_Push-Up_(HRP)_(Event_3).webm"
get kettle.webm "Kettlebell_crush_grip_push-up.webm"
get seals.ogv "Navy-seal-buds-training-push-ups.ogv"
get loop.gif "Man_Doing_Push_Ups_GIF_Animation_Loop.gif"
for f in *.webm *.ogv *.gif; do echo "$f $(ffprobe -v error -select_streams v:0 -show_entries stream=width,height,avg_frame_rate:format=duration -of csv=p=0 "$f" | tr '\n' ' ')"; done
qrencode -s 12 -m 4 -o qr.png "phone-env test code"
qrencode -s 12 -m 4 -o other.png "another code"
# Contact sheets, to see what's in them.
for f in tpush.webm hrp.webm kettle.webm seals.ogv loop.gif; do ffmpeg -loglevel error -y -i "$f" -vf "fps=1/2,scale=200:-1,tile=8x5" -frames:v 1 "sheet-${f%.*}.png"; done
nohup ffmpeg -loglevel error -re -loop 1 -framerate 10 -i qr.png -vf "scale=360:360,pad=640:480:140:60:gray,format=yuyv422" -f v4l2 /dev/video1 > back.log 2>&1 < /dev/null &
echo $! > back.pid
nohup ffmpeg -loglevel error -re -stream_loop -1 -i hrp.webm -vf "scale=640:480:force_original_aspect_ratio=decrease,pad=640:480:-1:-1,format=yuyv422,fps=15" -an -f v4l2 /dev/video0 > front.log 2>&1 < /dev/null &
echo $! > front.pid
sleep 3; cat back.log front.log; v4l2-ctl --list-devices; "$ANDROID_HOME/emulator/emulator" -webcam-list || true
