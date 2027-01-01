#!/bin/bash
# Updates the last release to this build on an emulator with a calendar that has a few weeks in it, and goes
# through the calendar in Plans: week, month, day, list, the arrows, and opening a day and an event.
# Usage: calendar-test.sh old.apk new.apk out-folder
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
# Where something with this text (or label) is on the screen; empty when it isn't there.
at() { # text, and the page to look on if it was read already
  if [ -n "${2:-}" ]; then echo "$2"; else texts; fi | python3 -c '
import re, sys
want, x = sys.argv[1], sys.stdin.read()
def find(rest):
    return next((n for n in re.findall(r"<node [^>]*>", x) if re.search(r" (?:text|content-desc)=\"" + re.escape(want) + rest + r"\"", n)), None)
n = find("") or find(r"[^\"]*")  # those very words, else something that starts with them
if n:
    a, b, c, d = map(int, re.search(r"bounds=\"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n).groups())
    print((a + c) // 2, (b + d) // 2)
' "$1"; }
tap() { # text
  local xy; xy=$(at "$1"); if [ -n "$xy" ]; then S input tap $xy; sleep 2; else say "FAIL  nothing called '$1' to tap"; fails=$((fails + 1)); fi
}

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put global window_animation_scale 1.0 > /dev/null
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
S settings put global auto_time 0 > /dev/null
S settings put global auto_time_zone 0 > /dev/null # or the pretend network puts the zone back to UTC now and then
S cmd alarm set-timezone America/Chicago > /dev/null # tells every app, which setprop alone doesn't
S setprop persist.sys.timezone America/Chicago
S date 121512002026.00 > /dev/null   # Tuesday noon

say "--- build $(basename "$OLD" .apk), then this one"
adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
for _ in 1 2 3 4 5; do
  S cmd role add-role-holder android.app.role.HOME $P > /dev/null
  case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
done
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 5
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over it" "Success" "$(cat "$OUT/install.txt")"

# A calendar of our own, the way a sync app writes one. Today is Tuesday, December 15.
C=content://com.android.calendar
SYNC="caller_is_syncadapter=true&account_name=test&account_type=LOCAL"
calendar() { # id, name, color
  S "content insert --uri '$C/calendars?$SYNC' --bind _id:i:$1 --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:$2 --bind calendar_displayName:s:$2 --bind calendar_color:i:$3 --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:1 --bind sync_events:i:1"
}
ms() { date -d "TZ=\"America/Chicago\" $1" +%s000; }
event() { # calendar, title, start, end
  S "content insert --uri '$C/events?$SYNC' --bind calendar_id:i:$1 --bind title:s:'$2' --bind dtstart:l:$(ms "$3") --bind dtend:l:$(ms "$4") --bind eventTimezone:s:America/Chicago"
}
allday() { S "content insert --uri '$C/events?$SYNC' --bind calendar_id:i:$1 --bind title:s:'$2' --bind dtstart:l:$(date -u -d "$3" +%s000) --bind dtend:l:$(date -u -d "$4" +%s000) --bind allDay:i:1 --bind eventTimezone:s:UTC"; }
calendar 71 School -16023485; calendar 72 Clubs -2350809
event 71 "CS lab" "2026-12-15 13:00" "2026-12-15 14:30"
event 72 "Rover meeting" "2026-12-15 13:30" "2026-12-15 15:00"
event 71 "Math final" "2026-12-16 10:00" "2026-12-16 12:00"
event 71 "Essay due" "2026-12-17 23:59" "2026-12-17 23:59"
event 72 "Bot night" "2026-12-18 18:00" "2026-12-18 21:00"
event 72 "Lunch" "2026-12-22 12:00" "2026-12-22 13:00"
allday 71 "Finals week" 2026-12-14 2026-12-19
S "content insert --uri '$C/events?$SYNC' --bind calendar_id:i:71 --bind title:s:'Lecture' --bind dtstart:l:$(ms "2026-12-02 09:00") --bind duration:s:P3000S --bind rrule:s:'FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=30' --bind eventTimezone:s:America/Chicago"
say "the phone's time: $(S date)"
say "events saved: $(S "content query --uri $C/events --projection title" | grep -c Row)"

read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
to_plans() { # it's left of Home; right after a start the emulator can miss the first swipe
  for _ in 1 2 3; do
    home; sleep 2; S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 4
    case "$(texts)" in *'text="To-do"'*) return ;; esac
  done
}
S am force-stop $P; to_plans
tap Calendar; sleep 2; shot 80-week
week=$(texts)
has "the calendar opens on this week" "Dec 13 – 19" "$week"
has "with an event at its time" "CS lab, 1:00" "$week"
has "and one next to it" "Rover meeting, 1:30" "$week"
has "all-day things on top" 'text="Finals week"' "$week"
S input swipe $((W / 2)) $((H * 45 / 100)) $((W / 2)) $((H * 75 / 100)) 400; sleep 2; shot 81-week-morning
has "scrolled up, a repeating class" "Lecture, 9:00" "$(texts)"
# Slow, and only once: a swipe that starts at the end of the day goes to the next room.
S input swipe $((W / 2)) $((H * 80 / 100)) $((W / 2)) $((H * 40 / 100)) 900; sleep 2; shot 82-week-evening
tap "Next week"; has "the arrow goes to next week" "Dec 20 – 26" "$(texts)"
tap "Go to today"; has "and Today comes back" "Dec 13 – 19" "$(texts)"
tap Month; shot 83-month
month=$(texts)
has "the month" "December 2026" "$month"
has "with what's on each day" "Tuesday, December 15, 3 events" "$month"
tap "Next month"; shot 84-next-month; has "and the next" "January 2027" "$(texts)"
tap "Go to today"; tap "Tuesday, December 22, 1 event"; shot 85-day
has "a day opens from the month" "Tue, Dec 22" "$(texts)"
tap "Go to today"; shot 86-today
has "today by itself" "Tue, Dec 15" "$(texts)"
tap List; shot 87-list
has "the list of what's coming" "Next 7 days" "$(texts)"
tap Month
S am force-stop $P; home; sleep 4; to_plans; tap Calendar; sleep 1
has "it remembers which one you like" "December 2026" "$(texts)"
S input swipe $((W * 85 / 100)) $((H / 2)) $((W * 20 / 100)) $((H / 2)) 250; sleep 4; page=$(texts)
case "$page" in *"Search apps"*) ;; *) say "   the first swipe got lost"; sleep 3; S input swipe $((W * 85 / 100)) $((H / 2)) $((W * 20 / 100)) $((H / 2)) 250; sleep 4; page=$(texts) ;; esac
has "a swipe still goes Home" "Search apps" "$page"
S pm revoke $P android.permission.READ_CALENDAR; to_plans; tap Calendar; shot 88-off
has "without access it says so" "Calendar is off" "$(texts)"

alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) say "FAIL  something crashed (crash.txt)"; fails=$((fails + 1)) ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
