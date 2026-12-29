#!/bin/bash
# Dark mode through a mode change. First with the last release (which keeps the phone dark too, since build
# 135), then with this build while something turns it light: a switch, a schedule, over and over.
# Usage: dark-test.sh old.apk new.apk out-folder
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
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
gray() { S settings get secure accessibility_display_daltonizer_enabled; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }
texts() { S uiautomator dump /sdcard/ui.xml > /dev/null; S cat /sdcard/ui.xml; }
until_is() { # seconds, expected, command...
  local n=$1 want=$2 got=""; shift 2
  for _ in $(seq "$n"); do got=$("$@"); [ "$got" = "$want" ] && break; sleep 1; done; echo "$got"
}
tap() { # text (the whole text)
  local xy; xy=$(texts | python3 -c '
import re, sys
n = next((n for n in re.findall(r"<node [^>]*>", sys.stdin.read()) if re.search(r" (?:text|content-desc)=\"" + re.escape(sys.argv[1]) + r"\"", n)), None)
if n:
    a, b, c, d = map(int, re.search(r"bounds=\"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n).groups())
    print((a + c) // 2, (b + d) // 2)
' "$1")
  if [ -n "$xy" ]; then S input tap $xy; sleep 2; else say "FAIL  nothing called '$1' to tap"; fails=$((fails + 1)); fi
}
# What apps are really shown, not what the setting says.
look() { case "$(S am get-config | head -1)" in *-notnight-*) echo light ;; *-night-*) echo dark ;; *) echo unknown ;; esac; }
setting() { S settings get secure ui_night_mode; }
other() { S am start -a android.intent.action.SHOW_ALARMS > /dev/null; sleep 3; }
front() { S dumpsys activity activities | grep -m1 topResumedActivity; }
stays() { # seconds, look
  for _ in $(seq "$1"); do [ "$(look)" = "$2" ] || { look; return; }; sleep 1; done; echo "$2"
}

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
S settings put global auto_time 0 > /dev/null
S settings put global auto_time_zone 0 > /dev/null # or the pretend network puts the zone back to UTC now and then
S cmd alarm set-timezone America/Chicago > /dev/null
S setprop persist.sys.timezone America/Chicago
S date 121512002026.00 > /dev/null   # Tuesday noon
S cmd uimode night yes > /dev/null
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
S pm grant $P android.permission.WRITE_SECURE_SETTINGS
for _ in 1 2 3 4 5; do
  S cmd role add-role-holder android.app.role.HOME $P > /dev/null
  case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
done
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 6; home

clock() { S date "$1" > /dev/null; S am broadcast -a android.intent.action.TIME_SET > /dev/null; }
night() { clock "$1"; check "Wind-down is on and gray" "1" "$(until_is 90 1 gray)"; home; }
schedule() { # dark from 10 PM to 7 AM
  S cmd uimode night custom_schedule > /dev/null; S cmd uimode time start 22:00 > /dev/null; S cmd uimode time end 07:00 > /dev/null
  # Android waits for the screen to go off before a schedule changes anything.
  S input keyevent KEYCODE_SLEEP; sleep 3; S input keyevent KEYCODE_WAKEUP; sleep 1; S wm dismiss-keyguard; sleep 1
}
pick_morning() { tap "Wind-down"; tap "Morning"; }

say "--- $(basename "$OLD" .apk): Wind-down at 11 PM, then Morning by hand, as on Dec 25"
check "dark at noon" "dark" "$(look)"
night 121522592026.55
check "still dark in Wind-down" "dark" "$(look)"
shot 01-old-winddown
pick_morning
check "color is back" "null" "$(until_is 20 null gray)"
check "the last release leaves it dark by itself" "dark" "$(stays 15 dark)"
check "and the setting on Dark" "2" "$(setting)"
S cmd uimode night no > /dev/null
check "and turns it dark again when something else makes it light (since build 135)" "dark" "$(until_is 30 dark look)"
shot 02-old-dark

say "--- this build"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over it" "Success" "$(cat "$OUT/install.txt")"
home
check "still dark" "dark" "$(until_is 40 dark look)"
check "the setting says Dark too" "2" "$(until_is 5 2 setting)"
has "car mode isn't left on" "no" "$(S cmd uimode car)"
shot 03-new-dark

say "--- the same change, and the phone goes light right then"
night 121622592026.55
pick_morning; S cmd uimode night no > /dev/null
check "dark again" "dark" "$(until_is 20 dark look)"
check "and color is back" "null" "$(until_is 20 null gray)"
check "it stays dark" "dark" "$(stays 15 dark)"
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE PhoneLook > /dev/null; sleep 4
page=$(texts); shot 04-page
has "Settings has the switch" "Keep the phone dark" "$page"
has "and says when it went light" "Last went light" "$page"
has "in which mode" "after Morning came on" "$page"
has "why" "switched to Light" "$page"
has "and what happened" "put it back to dark" "$page"

alive
say "--- in another app, with a schedule that says light at noon"
clock 121712002026.00; sleep 3; other
schedule
check "dark again" "dark" "$(until_is 30 dark look)"
check "the schedule is off, or it would be back tomorrow" "2" "$(until_is 5 2 setting)"
case "$(front)" in *$P*) say "FAIL  it took you out of the app"; fails=$((fails + 1)) ;; *) say "ok    you stay in the app you were in" ;; esac
shot 05-other-app

say "--- something that insists"
for i in 1 2 3; do S cmd uimode night no > /dev/null; until_is 15 dark look > "$OUT/insist-$i.txt"; sleep 1; done
S cmd uimode night no > /dev/null
check "it gives up instead of flickering" "light" "$(stays 12 light)"
night 121722592026.55
check "and tries again with the next mode" "dark" "$(until_is 20 dark look)"

say "--- switched off"
clock 121812002026.00; sleep 3; home; schedule
check "dark on a schedule day" "dark" "$(until_is 30 dark look)"
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE PhoneLook > /dev/null; sleep 4
tap "Keep the phone dark"
check "your schedule is back" "3" "$(until_is 15 3 setting)"
S cmd uimode night no > /dev/null
check "light mode is yours to use" "light" "$(stays 12 light)"
shot 06-off
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE PhoneLook > /dev/null; sleep 3
tap "Keep the phone dark"
check "on again, dark again" "dark" "$(until_is 20 dark look)"

say "--- without the laptop command"
S pm revoke $P android.permission.WRITE_SECURE_SETTINGS; sleep 3; home; sleep 3
S cmd uimode night no > /dev/null
check "nothing is changed" "light" "$(stays 12 light)"
home; shot 07-no-command

alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]|UiMode|CarMode" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) say "FAIL  something crashed (crash.txt)"; fails=$((fails + 1)) ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
