#!/bin/bash
# How fast Phone Env is and what it costs while nothing happens, for the last release and for this build:
# how long it takes to open, how busy each room keeps the phone while you only look at it, and how long the
# app itself works on each frame while you move between rooms (the emulator has no graphics chip, so the
# drawing after that says nothing here). It also says how much of the app Android had compiled ahead.
# Usage: speed-test.sh old.apk new.apk out-folder   (a new.dm next to new.apk is installed with it)
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env
HERE=$(dirname "$0")
mkdir -p "$OUT"
fails=0
say() { echo "$*" | tee -a "$OUT/result.txt"; }
fail() { say "FAIL  $*"; fails=$((fails + 1)); }
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
FROM=$(basename "$OLD" .apk); FROM=${FROM##*-}
D=/data/data/$P
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')

setup() {
  for _ in 1 2 3 4 5; do
    S cmd role add-role-holder android.app.role.HOME $P > /dev/null
    case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
  done
  S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
  S dumpsys deviceidle whitelist +$P > /dev/null
  home; sleep 5; home
}
prefs() { # every room on the map
  S am force-stop $P; sleep 1
  local owner; owner=$(S stat -c %u $D)
  S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><string name=\"room_layout\">Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1;Notes:-1,1;Apps:1,1</string><string name=\"weather_city\">Lincoln</string><string name=\"weather_lat\">40.81</string><string name=\"weather_lon\">-96.68</string></map>' > $D/shared_prefs/env_settings.xml; chown $owner:$owner $D/shared_prefs/env_settings.xml; chmod 660 $D/shared_prefs/env_settings.xml; restorecon $D/shared_prefs/env_settings.xml"
  S am force-stop $P
}
notes() { # something to look at in the Feed
  for i in $(seq 1 24); do S cmd notification post -S bigtext -t "'Message $i'" "speed$i" "'Something somebody wrote about plan number $i, long enough for two lines on the card.'" > /dev/null; done
}
opened() { # name: opening from nothing, the middle of nine. Android starts a killed Home again by itself, and notes how long it took.
  local all="" t
  home
  for _ in $(seq 9); do
    S logcat -b events -c > /dev/null
    S am force-stop $P; sleep 5
    t=$(S logcat -b events -d | grep "wm_activity_launch_time" | grep "$P/" | tail -1 | grep -oE "[0-9]+\]" | tr -d ']')
    [ -n "$t" ] || { S am start -W -n $P/.MainActivity > /dev/null; sleep 2; t=$(S logcat -b events -d | grep "wm_activity_launch_time" | grep "$P/" | tail -1 | grep -oE "[0-9]+\]" | tr -d ']'); }
    all="$all $t"
  done
  say "$1: opens in $(echo $all | tr ' ' '\n' | sort -n | awk '{a[NR]=$1} END {print a[int((NR+1)/2)]}') ms (all: $all)"
}
ticks() { S "cat /proc/$(S pidof $P)/stat" | sed 's/.*) //' | awk '{print $12 + $13}'; }
frames() { S dumpsys gfxinfo $P | grep -m1 -oE "Total frames rendered: [0-9]+" | grep -oE "[0-9]+"; }
idle() { # name, room
  sleep 6
  local t0 t1 f0 f1
  f0=$(frames); t0=$(ticks); sleep 15; t1=$(ticks); f1=$(frames)
  say "$1: looking at $2 for 15 s: $(((t1 - t0) * 10)) ms of work, $((f1 - f0)) frames"
}
swipe() { S input swipe $((W * $1 / 100)) $((H * $2 / 100)) $((W * $3 / 100)) $((H * $4 / 100)) 220; }
rooms() { # name
  home; idle "$1" Home
  swipe 50 30 50 80; idle "$1" Feed; shot "$1-feed"; home
  swipe 50 75 50 25; sleep 1; S input keyevent KEYCODE_ESCAPE; idle "$1" Search; home
  swipe 20 60 85 60; idle "$1" Plans; home
  swipe 85 60 15 60; idle "$1" Feedback; shot "$1-feedback"; home
  swipe 20 25 80 75; idle "$1" Review; shot "$1-review"; home
  swipe 80 80 20 30; idle "$1" Apps; shot "$1-apps"; home
  swipe 20 80 80 30; idle "$1" Notes; shot "$1-notes"; home
}
moves() { # name
  home
  : > "$OUT/frames-$1.txt"
  for round in 1 2 3; do
    for way in "50 30 50 80" "20 60 85 60" "85 60 15 60" "80 80 20 30"; do
      S dumpsys gfxinfo $P reset > /dev/null
      swipe $way; sleep 1.2
      adb shell dumpsys gfxinfo $P framestats >> "$OUT/frames-$1.txt"
      home
    done
  done
  python3 "$HERE/frame-work.py" "$OUT/frames-$1.txt" "$1: moving to a room and settling" | tee -a "$OUT/result.txt"
}
compiled() { say "$1: compiled ahead: $(S dumpsys package dexopt | grep -A6 "\[$P\]" | grep -oE "\[status=[^]]*\] \[reason=[^]]*\]" | head -1)"; }

everything() { # name
  compiled "$1"
  opened "$1"
  notes
  moves "$1"
  rooms "$1"
  # Freshly started and back on Home, so it isn't about which room was open last.
  S am force-stop $P; sleep 3; home; sleep 10; home; sleep 5
  S dumpsys meminfo $P > "$OUT/memory-$1.txt"
  say "$1: memory $(grep -m1 "TOTAL PSS" "$OUT/memory-$1.txt" | awk '{print int($3 / 1024)}') MB ($(grep -E "^ +(Java Heap|Native Heap|Code|Stack|Graphics|Private Other|System):" "$OUT/memory-$1.txt" | sed -E 's/^ +//; s/: +([0-9]+).*/ \1/' | tr '\n' ',') in KB)"
}

say "--- build $FROM"
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
setup; prefs
everything old
alive
S cmd package compile -m speed-profile -f $P > /dev/null; compiled "old, after a night on the charger"

say "--- this build"
DM="${NEW%.apk}.dm"
if [ -f "$DM" ]; then
  mkdir -p both; cp "$NEW" both/base.apk; cp "$DM" both/base.dm
  adb install-multiple -r both/base.apk both/base.dm > "$OUT/install.txt" 2>&1
else adb install -r "$NEW" > "$OUT/install.txt" 2>&1; fi
case "$(cat "$OUT/install.txt")" in *Success*|*Completed*) say "ok    installs over build $FROM" ;; *) fail "the update didn't install: $(tr "\n" " " < "$OUT/install.txt")" ;; esac
everything new
alive
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -200 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) fail "something crashed (crash.txt)" ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
