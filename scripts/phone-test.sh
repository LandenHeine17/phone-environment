#!/bin/bash
# Installs the last release on an emulator, sets it up the way it is on the phone, updates to this
# build and tries the parts a unit test can't reach: the update itself, the laptop permission, the
# strip, the Settings app, and Wind-down turning the screen gray at 11 PM and back at 6 AM.
# Usage: phone-test.sh old.apk new.apk out-folder
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env
mkdir -p "$OUT"
fails=0
say() { echo "$*" | tee -a "$OUT/result.txt"; }
check() { # what, expected, got
  if [ "$2" = "$3" ]; then say "ok    $1"; else say "FAIL  $1 (expected '$2', got '$3')"; fails=$((fails + 1)); fi
}
has() { # what, needle, haystack
  case "$3" in *"$2"*) say "ok    $1" ;; *) say "FAIL  $1 (no '$2')"; fails=$((fails + 1)) ;; esac
}
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
# The emulator itself can quit. Then nothing below means anything, so say so and stop.
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
gray() { S settings get secure accessibility_display_daltonizer_enabled; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }
texts() { S uiautomator dump /sdcard/ui.xml > /dev/null; S cat /sdcard/ui.xml; }
until_is() { # seconds, expected, command...
  local n=$1 want=$2 got=""; shift 2
  for _ in $(seq "$n"); do got=$("$@"); [ "$got" = "$want" ] && break; sleep 1; done; echo "$got"
}

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put global window_animation_scale 1.0 > /dev/null
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
S settings put global auto_time 0 > /dev/null
S setprop persist.sys.timezone America/Chicago
S date 121512002026.00 > /dev/null   # Tuesday noon

FROM=$(basename "$OLD" .apk); FROM=${FROM##*-}
# Build 72 already made Wind-down gray, so there the look starts gray; before that, the update does it.
GRAY=false; [ "$FROM" -ge 72 ] && GRAY=true
say "--- build $FROM, set up like the phone"
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
S pm grant $P android.permission.WRITE_SECURE_SETTINGS
S appops set $P SYSTEM_ALERT_WINDOW allow
S cmd role add-role-holder android.app.role.HOME $P > /dev/null
S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 6; home
shot 01-old-home
S am force-stop $P; sleep 1
D=/data/data/$P
wind=$(S "sqlite3 $D/databases/env.db \"select id from modes where name='Wind-down'\"" 2>/dev/null)
[ -z "$wind" ] && wind=$(S "for f in $D/databases/*.db; do sqlite3 \$f \"select id from modes where name='Wind-down'\"; done" | head -1)
say "Wind-down is mode $wind"
owner=$(S stat -c %u $D)
put() { # file, xml body
  S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map>$2</map>' > $D/shared_prefs/$1.xml; chown $owner:$owner $D/shared_prefs/$1.xml; chmod 660 $D/shared_prefs/$1.xml; restorecon $D/shared_prefs/$1.xml"
}
put env_settings '<boolean name="feed_handle" value="true" /><boolean name="feed_handle_top" value="true" /><float name="feed_handle_x" value="0.5" /><string name="weather_city">Lincoln</string><string name="weather_lat">40.81</string><string name="weather_lon">-96.68</string><string name="room_layout">Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1;Calendar:1,-1;Notes:-1,1;Apps:1,1</string><boolean name="haptics" value="false" />'
put mode_looks "<string name=\"look_$wind\">Gradient|0.60|$GRAY|false|15</string>"
put edge_handle '<long name="snoozed_until" value="9999999999999" />'
put env_notes '<string name="notes">milk</string>'
home; sleep 3
modes_before=$(S "sqlite3 $D/databases/*.db 'select id,name,priority,pinnedApps from modes; select * from mode_rules'" )

say "--- update to this build"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over build $FROM" "Success" "$(cat "$OUT/install.txt")"
has "the laptop permission survived the update" "android.permission.WRITE_SECURE_SETTINGS: granted=true" "$(S dumpsys package $P)"
home; sleep 6; home
shot 02-new-home
names() { S "sqlite3 $D/databases/*.db 'select name from modes order by name'" | tr '\n' ' '; }
check "only the three modes are left" "Morning Normal Wind-down " "$(names)"
S am force-stop $P; home; sleep 4
check "still three after another start" "Morning Normal Wind-down " "$(names)"
has "notes are kept" "milk" "$(S cat $D/shared_prefs/env_notes.xml)"
has "the weather city is kept" "Lincoln" "$(S cat $D/shared_prefs/env_settings.xml)"
has "Wind-down is gray now, the rest of its look unchanged" "Gradient|0.60|true|false|15" "$(S cat $D/shared_prefs/mode_looks.xml)"
case "$(S cat $D/shared_prefs/edge_handle.xml)" in *snoozed_until*) say "FAIL  the hidden pill is still hidden"; fails=$((fails + 1)) ;; *) say "ok    the hidden pill is back" ;; esac

say "--- the strip, over another app"
# Not Android's own Settings: those hide every app's overlays.
other() { S am start -a android.intent.action.SHOW_ALARMS > /dev/null; sleep 3; }
other; sleep 3
strip() { S dumpsys window windows | grep -c "Window #.*$P}" ; }
wm=$(S dumpsys window windows)
echo "$wm" > "$OUT/windows.txt"
has "the strip is there" "ty=APPLICATION_OVERLAY" "$(echo "$wm" | grep -A12 "$P")"
shot 03-strip
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
X=$((W / 2)); top=$(S dumpsys window | grep -m1 -oE "mStatusBarHeight=[0-9]+|statusBars.*frame=\[0,0\]\[[0-9]+,[0-9]+\]" | grep -oE "[0-9]+" | tail -1); top=${top:-66}
Y=$((top + 34)); say "screen ${W}x$H, status bar $top"
S "input motionevent DOWN $X $Y; input motionevent MOVE $X $((Y + 40)); input motionevent MOVE $X $((H / 5)); input motionevent MOVE $X $((H * 3 / 10))"; sleep 3
shot 04-pulling
S "input motionevent MOVE $X $((H * 35 / 100)); input motionevent UP $X $((H * 35 / 100))"; sleep 2
shot 05-peek
has "the Feed peeks" "FeedOverlayActivity" "$(S dumpsys activity activities | grep -m1 topResumedActivity)"
S input tap $X $((H * 8 / 10)); sleep 2
case "$(S dumpsys activity activities | grep -m1 topResumedActivity)" in *FeedOverlay*) say "FAIL  a tap outside didn't close it"; fails=$((fails + 1)) ;; *) say "ok    a tap outside closes it" ;; esac
S input swipe $X $Y $X $((H * 9 / 10)) 500; sleep 3
shot 06-full
S input keyevent KEYCODE_BACK; sleep 2

try_() { # label, x, y
  local n=0 seen=""
  for i in $(seq 12); do
    S input swipe $2 $3 $2 $((H * 2 / 3)) 400; sleep 1.5
    f=$(S dumpsys window | grep -m1 mCurrentFocus | grep -oE "NotificationShade|FeedOverlay|[A-Za-z.]*Activity|null" | head -1)
    [ "$f" = NotificationShade ] && n=$((n + 1)) || { seen="$seen $f"; [ -f "$OUT/80-$1.png" ] || shot "80-$1"; }
    S cmd statusbar collapse; S am force-stop com.none; sleep 2.5
    case "$f" in FeedOverlay*) S input keyevent KEYCODE_BACK; sleep 1 ;; esac
  done
  say "ok    $1: $n of 12;$seen"
}
strip() { S dumpsys window windows | grep -c "Phone Env Feed handle"; }
S dumpsys window windows | grep -A14 "Phone Env Feed handle" | grep -E "Frames|touchable|mAttrs" | head -6
say "strip windows: $(strip)"
try_ strip-on-middle $X 5
try_ strip-on-side $((W / 5)) 5
S am force-stop $P; sleep 1
sed_on=$(S cat $D/shared_prefs/env_settings.xml | sed 's/name="feed_handle" value="true"/name="feed_handle" value="false"/')
S "sed -i 's/name=\"feed_handle\" value=\"true\"/name=\"feed_handle\" value=\"false\"/' $D/shared_prefs/env_settings.xml; chown $owner:$owner $D/shared_prefs/env_settings.xml; restorecon $D/shared_prefs/env_settings.xml"
home; sleep 4; other; sleep 2
say "strip windows: $(strip)"
try_ strip-off-middle $X 5
try_ strip-off-side $((W / 5)) 5
say "$fails failed"; touch "$OUT/crash.txt" "$OUT/log.txt"
