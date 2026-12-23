#!/bin/bash
# Installs the last release on an emulator with a photo album behind Home and every other screen, and
# measures what the photos cost while it moves between rooms: how many are opened, how much goes to the
# graphics chip, and how long that holds up drawing. Then the same with this build. (Frame times say
# little here: the emulator has no graphics chip, so every frame is slow.) Then it looks at where a face
# ends up in photos taken like a phone takes them.
# Usage: pictures-test.sh old.apk new.apk out-folder
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env
HERE=$(dirname "$0")
mkdir -p "$OUT"
fails=0
say() { echo "$*" | tee -a "$OUT/result.txt"; }
fail() { say "FAIL  $*"; fails=$((fails + 1)); }
has() { # what, needle, haystack
  case "$3" in *"$2"*) say "ok    $1" ;; *) fail "$1 (no '$2')" ;; esac
}
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }

python3 -m pip install -q pillow numpy scikit-image 2>&1 | tail -1
python3 "$HERE/test-photos.py" photos || { say "FAIL  no test photos"; exit 1; }

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
FROM=$(basename "$OLD" .apk); FROM=${FROM##*-}
say "--- build $FROM"
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
for _ in 1 2 3 4 5; do
  S cmd role add-role-holder android.app.role.HOME $P > /dev/null
  case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
done
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 6; home; S am force-stop $P; sleep 1
D=/data/data/$P
owner=$(S stat -c %u $D)
put() { # file, xml body
  S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map>$2</map>' > $D/shared_prefs/$1.xml; chown $owner:$owner $D/shared_prefs/$1.xml; chmod 660 $D/shared_prefs/$1.xml; restorecon $D/shared_prefs/$1.xml"
}
version=10
album() { # folder of photos, minutes for each (0 = each visit)
  S am force-stop $P; sleep 1
  S "rm -rf /data/local/tmp/album $D/files/looks $D/shared_prefs/photo_faces.xml"
  adb push "photos/$1" /data/local/tmp/album > /dev/null
  S "mkdir -p $D/files/looks; cp -r /data/local/tmp/album $D/files/looks/album-0; chown -R $owner:$owner $D/files/looks; restorecon -R $D/files/looks"
  version=$((version + 1))
  put mode_looks "<string name=\"look_0\">Album|0.30|false|false|$2</string><string name=\"screens\">on=true;another=false</string><int name=\"photo_version\" value=\"$version\" />"
  S am force-stop $P # Android starts Home again by itself, maybe before the album was there
}
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
trips() { # there and back between Home and the rooms around it
  for _ in 1; do
    S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 1.6
    S input swipe $((W * 85 / 100)) $((H * 12 / 100)) $((W * 20 / 100)) $((H * 12 / 100)) 250; sleep 1.6
    S input swipe $((W * 85 / 100)) $((H / 2)) $((W * 20 / 100)) $((H / 2)) 250; sleep 1.6
    S input keyevent KEYCODE_HOME; sleep 1.6
  done
}
measure() { # name
  home; sleep 4
  trips > /dev/null # everything warm
  # The emulator fills a trace fast, so it follows one round at a time.
  adb shell atrace --async_start -b 131072 -a $P gfx view > /dev/null 2>&1
  trips > /dev/null
  adb shell atrace --async_stop > "$OUT/trace.txt" 2>/dev/null
  python3 "$HERE/photo-cost.py" "$OUT/trace.txt" "$(S pidof $P)" "$1" 2>&1 | tee -a "$OUT/result.txt"
  mv "$OUT/trace.txt" "trace-$1.txt"
}
trips_home() { S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 2; S input keyevent KEYCODE_HOME; sleep 6; }
known() { S cat $D/shared_prefs/photo_faces.xml | grep -c album-0; }
plain() {
  S am force-stop $P; sleep 1
  put mode_looks '<string name="look_0">Tinted|0.30|false|false|15</string>'
  S am force-stop $P
}
round() { # old or new
  plain; measure "$1-wallpaper"
  album big 15; measure "$1-album-15min"; shot "$1-album"
  album big 0; measure "$1-album-each-visit"
  # A photo is looked at before it's first shown, which is slow here, so let that finish.
  [ "$1" = new ] && for _ in $(seq 40); do [ "$(known)" -ge 10 ] && break; sleep 3; done
  [ "$1" = new ] && say "photos looked at: $(known)"
  shot "$1-visit-1"; trips_home; shot "$1-visit-2"
}
faces() { # old or new
  for one in left turned group lost; do
    album "$one" 15; home; sleep 6
    # The first look at a photo takes a while here: the emulator translates the face finder's ARM code.
    [ "$1" = new ] && for _ in $(seq 60); do S cat $D/shared_prefs/photo_faces.xml | grep -q album-0 && break; sleep 1; done
    [ "$1" = new ] && has "a face is found in '$one'" ";0." "$(S cat $D/shared_prefs/photo_faces.xml)"
    [ "$1$one" = newlost ] && has "and an old copy lying on its side is turned" ",90;0." "$(S cat $D/shared_prefs/photo_faces.xml)"
    [ "$1" = new ] && say "found in $one: $(S cat $D/shared_prefs/photo_faces.xml | grep -o '>[0-9]*,[^<]*' | tail -3 | tr '\n' ' ')"
    sleep 4; shot "$1-face-$one"
  done
}
faces old
round old
alive

say "--- update to this build"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over build $FROM" "Success" "$(cat "$OUT/install.txt")"
faces new
round new
cmp -s "$OUT/new-visit-1.png" "$OUT/new-visit-2.png" && fail "the album doesn't move on when you come back"
alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]|mlkit|TransportRuntime" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) fail "something crashed (crash.txt)" ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
