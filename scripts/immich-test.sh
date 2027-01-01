#!/bin/bash
# Updates the last release (with an album already behind Home) to this build, connects it to a real Immich
# running next to the emulator, picks photos for Home and for the lock screen, and looks at what shows.
# Usage: immich-test.sh old.apk new.apk out-folder
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env
HERE=$(dirname "$0")
mkdir -p "$OUT"
fails=0
say() { echo "$*" | tee -a "$OUT/result.txt"; }
fail() { say "FAIL  $*"; fails=$((fails + 1)); }
check() { [ "$2" = "$3" ] && say "ok    $1: $3" || fail "$1: '$3', not '$2'"; }
has() { case "$3" in *"$2"*) say "ok    $1" ;; *) fail "$1 (no '$2')" ;; esac; }
hasnt() { case "$3" in *"$2"*) fail "$1" ;; *) say "ok    $1" ;; esac; }
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }
texts() { S uiautomator dump /sdcard/ui.xml > /dev/null; S cat /sdcard/ui.xml; }
wait_for() { # seconds, text
  for _ in $(seq "$1"); do case "$(texts)" in *"$2"*) return 0 ;; esac; sleep 1; done; fail "never saw '$2'"; return 1
}
spot() { # the start of a text or description -> x y
  texts | python3 -c '
import re, sys
want = re.escape(sys.argv[1])
nodes = re.findall(r"<node [^>]*>", sys.stdin.read())
n = next((n for w in (want + "\"", want) for n in nodes if re.search(r" (?:text|content-desc)=\"" + w, n)), None)
if n:
    a, b, c, d = map(int, re.search(r"bounds=\"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n).groups())
    print((a + c) // 2, (b + d) // 2)
' "$1"
}
tap() { local xy; xy=$(spot "$1"); [ -n "$xy" ] && { S input tap $xy; sleep 2; } || fail "nothing called '$1' to tap"; }
down() { S input swipe $((W / 2)) $((H * 75 / 100)) $((W / 2)) $((H * 35 / 100)) 400; sleep 1; }
find_down() { for _ in 1 2 3 4 5; do [ -n "$(spot "$1")" ] && return; down; done; }
hue() { # which photo's color fills the middle of a screenshot
  python3 - "$OUT/$1.png" <<'Y'
import colorsys, sys
from PIL import Image
i = Image.open(sys.argv[1]).convert("RGB"); w, h = i.size
c = i.crop((int(w * .04), int(h * .30), int(w * .12), int(h * .80))).resize((1, 1), Image.BOX).getpixel((0, 0))
hh, s, v = colorsys.rgb_to_hsv(*[x / 255 for x in c])
print("none" if s < .3 else round(hh * 360 / 45) % 8 + 1)
Y
}
page() { S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE "$1" > /dev/null; sleep 4; }
wallpaper() { S dumpsys wallpaper | python3 -c '
import re, sys
t = sys.stdin.read(); part = t.split("Lock wallpaper state:" if sys.argv[1] == "lock" else "System wallpaper state:")
m = re.search(r"id=(\d+)", part[1]) if len(part) > 1 else None
print(m.group(1) if m else "none")' "$1"; }
lock_again() { S input keyevent KEYCODE_SLEEP; sleep "${1:-5}"; S input keyevent KEYCODE_WAKEUP; sleep 2; }
unlock() { S wm dismiss-keyguard; sleep 2; }
photos_here() { S ls $D/files/looks/immich | grep -c jpg; }
synced() { S cat $D/shared_prefs/immich.xml | grep -o 'synced" value="[0-9]*' | grep -o '[0-9]*$'; }
six_hours() { # is the album still on Android's schedule (builds 139 to 222 read it every 6 hours)?
  rm -rf work; mkdir work
  for f in androidx.work.workdb androidx.work.workdb-wal androidx.work.workdb-shm; do adb pull $D/no_backup/$f work/$f > /dev/null 2>&1; done
  python3 -c '
import sqlite3
rows = sqlite3.connect("work/androidx.work.workdb").execute("select w.state, w.interval_duration from workspec w join workname n on n.work_spec_id = w.id where n.name = \"immich\"").fetchall()
# 0 waiting, 1 running, 4 blocked; anything else has ended
print("every %d h" % (rows[0][1] // 3600000) if rows and rows[0][0] in (0, 1, 4) else "no")'
}

python3 -m pip install -q pillow 2>&1 | tail -1
"$HERE/immich-server.sh" "${IMMICH_VERSION:-v4.0.1}" 8 || { say "FAIL  no Immich to test with"; exit 1; }
. ./immich.env
echo "::add-mask::$IMMICH_KEY"; echo "::add-mask::$IMMICH_WEAK_KEY"

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put system screen_off_timeout 1800000 > /dev/null
S locksettings set-disabled false > /dev/null
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
for _ in 1 2 3 4 5; do
  S cmd role add-role-holder android.app.role.HOME $P > /dev/null
  case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
done
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 6; home; D=/data/data/$P
say "the last release checks the album by itself: $(six_hours)"
S am force-stop $P; sleep 1
owner=$(S stat -c %u $D)
python3 -c "
from PIL import Image
import os
os.makedirs('album-0', exist_ok=True)
for i in range(3): Image.new('RGB', (1200, 1600), (191, 191, 48)).save(f'album-0/{i:03d}.jpg')"
adb push album-0 /data/local/tmp/album-0 > /dev/null
S "mkdir -p $D/files/looks; cp -r /data/local/tmp/album-0 $D/files/looks/; chown -R $owner:$owner $D/files/looks; restorecon -R $D/files/looks"
S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><string name=\"look_0\">Album|0.20|false|false|5</string><int name=\"photo_version\" value=\"5\" /></map>' > $D/shared_prefs/mode_looks.xml; chown $owner:$owner $D/shared_prefs/mode_looks.xml; chmod 660 $D/shared_prefs/mode_looks.xml; restorecon $D/shared_prefs/mode_looks.xml"
S am force-stop $P

say "--- update"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over the last release" "Success" "$(cat "$OUT/install.txt")"
home; sleep 20; home; shot 01-album-after-update
has "the background settings are still there" "Album|0.20|false|false|5" "$(S cat $D/shared_prefs/mode_looks.xml)"
check "and the album still shows" "2" "$(hue 01-album-after-update)"
check "nothing checks the album by itself anymore" "no" "$(six_hours)"
SYSTEM=$(wallpaper system); LOCKED=$(wallpaper lock)

say "--- connect"
page Home; has "Settings has one Wallpaper row" "Home: an album. Lock screen: the phone" "$(texts)"; shot 02-home-page
tap "Wallpaper"; shot 03-wallpaper; has "both screens are on it" "Lock screen" "$(texts)"; has "with the album that was there" "3 photos, one at random" "$(texts)"
find_down "How dark"; shot 03-wallpaper-home-more; S input swipe $((W / 2)) $((H * 35 / 100)) $((W / 2)) $((H * 80 / 100)) 300; sleep 1
tap "Lock screen"; shot 03-wallpaper-lock; has "the lock screen is the phone's own" "leaves your lock screen alone" "$(texts)"
tap "Immich"; shot 03-connect
type_in() { tap "$1"; S input keycombination 113 29 > /dev/null; S input text "$2"; sleep 1; S input keyevent KEYCODE_BACK; sleep 1; }
type_in "Immich address" "http://example.com"; type_in "API key" "wrong-key-wrong-key-wrong"
find_down Connect; tap "Connect"; sleep 2; has "a public http address is refused" "encrypted" "$(texts)"; shot 04-refused
type_in "http://example.com" "10.0.2.2:2283"; find_down Connect; tap "Connect"
wait_for 25 "accept that key" && say "ok    a wrong key is refused"; shot 04-wrong-key
S input swipe $((W / 2)) $((H * 40 / 100)) $((W / 2)) $((H * 80 / 100)) 300; sleep 1
S am force-stop $P; page Immich # an empty key field again
type_in "Immich address" "10.0.2.2:2283"; type_in "API key" "$IMMICH_KEY"; find_down Connect; tap "Connect"
wait_for 20 "Wallpapers"; shot 05-albums; tap "Wallpapers"
wait_for 30 "8 photos"; shot 06-album; has "the album's own count, without the one in the trash" "8 photos" "$(texts)"

say "--- pick"
tap "Home"; sleep 5; shot 07-picker
tap "Photo 1"; tap "Photo 3"
wait_for 20 "Home doesn"; shot 08-picked-home
has "photo 1 is picked" "Photo 1, picked for Home" "$(texts)"
tap "Use them on Home"
tap "Lock screen"; tap "Photo 2"; tap "Photo 5"; tap "Photo 3"
wait_for 20 "Your lock screen doesn"; shot 09-picked-lock
has "a photo can be in both" "Photo 3, picked for the lock screen, on Home" "$(texts)"
read -r x y < <(spot "Photo 5"); S input swipe $x $y $x $y 900; sleep 1; shot 10-how-it-looks-soon
wait_for 30 "How it looks on your screen"; shot 10-how-it-looks
has "holding one shows how it looks" "How it looks on your screen" "$(texts)"; tap "Done"
tap "Use them on the lock screen"; sleep 6; shot 11-in-use
check "the picked photos are on the phone, and no others" "4" "$(S ls $D/files/looks/immich | grep -c jpg)"
[ "$(wallpaper lock)" != "$LOCKED" ] && say "ok    the lock screen has a picture of its own" || fail "the lock screen's wallpaper didn't change"
check "the home screen's wallpaper wasn't touched" "$SYSTEM" "$(wallpaper system)"
S input keyevent KEYCODE_BACK; sleep 2; shot 12-page
page Home; shot 13-home-page; has "the Wallpaper row says so" "Home and lock screen: Immich" "$(texts)"
tap "Wallpaper"; sleep 3; shot 14-wallpaper; has "Home's two" "2 photos, one at random" "$(texts)"
tap "Lock screen"; sleep 2; shot 15-wallpaper-lock; has "the lock screen's three" "3 photos, one at random" "$(texts)"

alive
say "--- the lock screen"
S logcat -b events -c > /dev/null
before=$(wallpaper lock); lock_again; shot 20-lock
check "it stays for an hour" "$before" "$(wallpaper lock)"
unlock; page Background; tap "Lock screen"; find_down "Each time it locks"; shot 21-every; tap "Each time it locks"; home
seen=""; last=0; again=0
for i in $(seq 9); do
  lock_again; shot "22-lock-$i"; h=$(hue "22-lock-$i"); seen="$seen $h"; [ "$h" = "$last" ] && again=$((again + 1)); last=$h; unlock
done
say "lock screen, nine times: $seen"
check "only photos picked for it, and all of them" "2 3 5" "$(echo $seen | tr ' ' '\n' | sort -u | tr '\n' ' ' | sed 's/ $//')"
check "never the same twice in a row" "0" "$again"
check "the home screen's wallpaper still wasn't touched" "$SYSTEM" "$(wallpaper system)"
sleep 8; adb logcat -c; seen=""; last=$h; again=0
for i in $(seq 6); do # off and right back on, half a second and one and a half apart
  before=$(wallpaper lock); S "input keyevent KEYCODE_SLEEP; sleep $((i % 2)).5; input keyevent KEYCODE_WAKEUP"; sleep 1.5
  shot "23-quick-$i"; h=$(hue "23-quick-$i"); seen="$seen $h"; [ "$h" = "$last" ] && again=$((again + 1)); last=$h
  [ "$(wallpaper lock)" = "$before" ] && fail "turned right back on, time $i: it didn't change"; unlock; sleep 6
done
say "turned right back on, six times: $seen"; check "another photo every time" "0" "$again"
before=$(wallpaper lock); S "input keyevent KEYCODE_SLEEP; input keyevent KEYCODE_WAKEUP"; sleep 3; unlock
[ "$(wallpaper lock)" != "$before" ] && say "ok    also with no pause at all" || fail "with no pause at all it didn't change"
say "how long it took: $(adb logcat -d -s EnvLockScreen | grep -o 'a new photo after.*' | sed 's/a new photo after //' | tr '\n' ';')"
S logcat -b events -d | grep relaunch | sed 's/.*relaunch/relaunch/' | sort | uniq -c > "$OUT/relaunch.txt"; say "apps started over because of it: $(cat "$OUT/relaunch.txt" | tr '\n' ' ')"

say "--- Home"
page Background; tap "Home"; find_down "Each visit"; tap "Each visit"; home
seen=""
for i in $(seq 6); do page Main; home; sleep 5; shot "30-home-$i"; seen="$seen $(hue "30-home-$i")"; done
say "Home, six times: $seen"
check "only photos picked for Home, both of them" "1 3" "$(echo $seen | tr ' ' '\n' | sort -u | tr '\n' ' ' | sed 's/ $//')"

alive
say "--- the album changes"
python3 "$HERE/immich-fill.py" remove 1; python3 "$HERE/immich-fill.py" add
was=$(synced); home; page Background; page Immich; sleep 3; tap "Home"; sleep 5; page Main; home
check "opening the pages doesn't sync" "$was" "$(synced)"; check "so the photos are as they were" "4" "$(photos_here)"
page Background; tap "Home"; find_down "Sync now"; shot 39-before-sync; has "it says when it last did" "8 photos. Synced" "$(texts)"
tap "Sync now"; sleep 8; shot 39-synced; [ "$(synced)" != "$was" ] && say "ok    Sync now on the Wallpaper page does" || fail "Sync now on the Wallpaper page did nothing"
has "and says so" "Synced just now" "$(texts)"
check "the one that left is gone from the phone" "3" "$(photos_here)"
page Immich; tap "Home"; sleep 5; shot 40-after-sync
has "the new one is there to pick" "Photo 8" "$(texts)"; hasnt "but not picked" "Photo 1, picked" "$(texts)"
home; seen=""
for i in 1 2 3; do page Main; home; sleep 4; shot "41-home-$i"; seen="$seen $(hue "41-home-$i")"; done
check "Home shows the one that's left" "3 3 3" "$(echo $seen)"

say "--- Immich can't be reached"
(cd immich && docker compose stop immich-server > /dev/null 2>&1)
page Background; tap "Home"; find_down "Sync now"; tap "Sync now"; sleep 14; shot 50-offline
has "it says so on the Wallpaper page" "reach Immich" "$(texts)"; check "and the photos stay" "3" "$(photos_here)"
page Immich; has "and on the Immich page" "reach Immich" "$(texts)"; tap "Home"; sleep 3; tap "Photo 4"; sleep 14; page Main; page Immich; shot 50-waiting
has "a photo picked now waits" "1 photo you picked isn" "$(texts)"; tap "Home"; sleep 3; tap "Photo 4"; sleep 3; page Main
lock_again; shot 51-offline-lock; h=$(hue 51-offline-lock); case "$h" in 2|3|5) say "ok    the lock screen goes on: $h" ;; *) fail "the lock screen shows $h" ;; esac
unlock; S am force-stop $P; home; sleep 6; home; lock_again; shot 52-restarted; a=$(hue 52-restarted); unlock; lock_again; shot 53-restarted; b=$(hue 53-restarted); unlock
[ "$a" != "$b" ] && say "ok    and after a restart: $a, then $b" || fail "after a restart it stays on $a"

say "--- Share status"
page Main; tap "Share status"; sleep 6; shot 54-share-status; report=$(texts | tr '\n' ' ' | sed "s/&apos;/'/g")
immich=$(echo "$report" | grep -oE "Immich: connected[^&]*" | head -1); lock=$(echo "$report" | grep -oE "lock screen: Immich[^&]*" | head -1); say "   $immich"; say "   $lock"
has "says how Immich syncs, and when it did" "only syncs when you tap Sync now, last " "$immich"; hasnt "a real time" "last never" "$immich"
has "what went wrong last, after a restart too" "had a problem: the server didn't answer" "$immich"
has "how the lock screen's photo changes" "3 photos on this phone, a new one each time the screen turns off" "$lock"
has "when it did, and how quickly" "ago (it took " "${lock/just now/now ago}"
home

say "--- the key"
hasnt "isn't stored readable" "$IMMICH_KEY" "$(S grep -rl "$IMMICH_KEY" $D | sed "s/.*/$IMMICH_KEY/")"
hasnt "isn't in the log" "$IMMICH_KEY" "$(adb logcat -d)"
page Immich; for _ in 1 2 3 4; do down; done; shot 60-bottom; tap "Disconnect Immich"; sleep 1; shot 61-asking; tap "Disconnect"; sleep 3
has "back to the start" "API key" "$(texts)"; check "its photos are gone" "0" "$(S ls $D/files/looks/immich | grep -c jpg)"
home; shot 62-home-after

say "--- one screen's pictures on the other"
S "mkdir -p $D/files/looks; cp /data/local/tmp/album-0/000.jpg $D/files/looks/mode-0.jpg; chown -R $owner:$owner $D/files/looks; restorecon -R $D/files/looks"
S am force-stop $P; page Background; tap "Home"; tap "One photo"; sleep 2; shot 70-one-photo
before=$(wallpaper lock); tap "Use this on the lock screen too"; sleep 1; shot 71-asks; has "it asks before the lock screen's picture goes" "Replace your lock screen picture" "$(texts)"
check "and nothing changed yet" "$before" "$(wallpaper lock)"; tap "Replace it"; sleep 5; shot 72-both
[ "$(wallpaper lock)" != "$before" ] && say "ok    then the lock screen has it" || fail "the lock screen didn't take it"
page Home; has "the row says it's the same" "Home and lock screen: one photo" "$(texts)"
lock_again; shot 73-lock; check "it shows there" "2" "$(hue 73-lock)"; check "the home screen's wallpaper wasn't touched" "$SYSTEM" "$(wallpaper system)"; unlock

alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) fail "something crashed (crash.txt)" ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
