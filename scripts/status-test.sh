#!/bin/bash
# Share status on an emulator, updated over the last release: the report is true, what's on the page is exactly
# what gets shared, and nothing private is in it. Everything private here is made up and says "Zebra".
# Usage: status-test.sh old.apk new.apk out-folder
set -u
. "$(dirname "$0")/alarm-lib.sh"
D=/data/data/$P; CHATS=com.groupme.android; KEEP=com.google.android.keep
hasnt() { if echo "$3" | grep -qi -- "$2"; then bad "$1 ('$2' is there)"; else ok "$1"; fi; }
db() { S "sqlite3 $D/databases/*.db \"$1\""; }
chat() { S "am start-foreground-service -n $CHATS/dev.landen.pretend.Pretend --es do chat --es title '$1' --ez group $2 --esa lines '$3'" > /dev/null; sleep 3; }
status() { S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Main > /dev/null; sleep 3; tap "Share status"; sleep 4; }
# What was copied, as another app gets it when you paste.
pasted() { S rm -f /data/data/$KEEP/files/got.txt; S am start -S -n $KEEP/standin.Notes --ez clip true > /dev/null; sleep 3; S cat /data/data/$KEEP/files/got.txt; }
made() { echo "$1" | grep -oE "made .* UTC"; }
# The report as the page shows it.
shown() { texts | python3 -c '
import html, re, sys
for m in re.findall(r" text=\"([^\"]*)\"", sys.stdin.read()):
    t = html.unescape(m)
    if t.startswith("PHONE ENV STATUS"): print(t); break
'; }

say "--- set up"
"$(dirname "$0")/stand-in/build.sh" stand-in.apk || { say "FAIL  the stand-in did not build"; exit 1; }
setup
adb install -g "$(dirname "$NEW")/pretend/chats.apk" > /dev/null || bad "the pretend chats didn't install"
adb install -r stand-in.apk > /dev/null 2>&1 || bad "the stand-in didn't install"
S pm revoke $P android.permission.WRITE_SECURE_SETTINGS
S pm revoke $P android.permission.RECORD_AUDIO
S pm revoke $P android.permission.ACCESS_FINE_LOCATION

say "--- something private everywhere"
home
chat "Zebra Quill" false "Zebra Quill: dinner at Zebra Grill tomorrow at 7?"
chat "Zebra Club" true "Ana Zebra: can everyone send me their zebra size by Friday?"
db "insert into todos (title,dueAt,hasTime,datePhrase,sourceFeedItemId,sourcePackage,patternKey,origin,status,createdAt,doneAt,dedupeKey,dirty,deleted) values ('Buy a Zebra',null,0,null,null,null,null,'manual','active',1,null,'z',1,0)"
S "am start -n $P/.share.ShareActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Zebra\ gate\ code'" > /dev/null; sleep 3; tap "Save as a note"; S input keyevent KEYCODE_BACK
say "suggestions waiting: $(db "select count(*) from calendar_ideas where status='review'")"

say "--- an alarm rings"
clock 123006592026.00
alarms '[{"id":1,"hour":7,"minute":0,"on":true,"ramp":0,"volume":80,"days":[1,2,3,4,5,6,7],"label":"Zebra class","challenges":[],"snooze":5,"snoozes":3}]'
clock 123006592026.55
check "it rings" playing "$(until_is 20 playing sound)"
tap "Turn off"; check "and is turned off" off "$(until_is 6 off rings)"

say "--- the page"
home; S input swipe $((W / 2)) $((H / 2)) $((W / 2)) $((H * 85 / 100)) 250; sleep 3; home
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Main > /dev/null; sleep 3; shot big-70-settings
status; shot big-71-share-status
text=$(shown); echo "$text" > "$OUT/report.txt"; echo "$text" | sed 's/^/   /' | tee -a "$OUT/result.txt"
say "   (${#text} letters)"
has "it says which build" "Build 0.1." "$text"
hasnt "nothing private in it" zebra "$text"
hasnt "no part failed" "couldn't be read" "$text"
has "the laptop command didn't go through" "bar) went through: no" "$text"
has "the microphone is off" "microphone" "$(echo "$text" | grep "not allowed:")"
has "notification access is on" "notification access: on, connected" "$text"
has "the alarm is planned" "planned with Android" "$text"
has "and it rang" "rang once" "$text"
has "turned off" "turned off once" "$text"
has "nothing ended it while it rang" "ended while it was ringing, and started again: never" "$text"
has "the to-do and the note are counted" "1 notes, 1 to-dos" "$text"
has "Immich and GitHub aren't connected" "Immich: not connected GitHub: not connected" "$(echo "$text" | grep -oE "(Immich|GitHub): not connected" | tr '\n' ' ')"
has "the lock screen is the phone's" "lock screen: left to the phone" "$text"
has "no feedback yet" "feedback notes: 0 not sent yet, 0 on GitHub" "$text"
hasnt "no Android names for permissions" "_\|access fine\|record audio" "$(echo "$text" | sed -n '/^Permissions/,/^$/p')"
has "so are the suggestions" "waiting" "$(echo "$text" | grep -A2 "Suggestions in")"

say "--- something gets fixed"
S pm grant $P android.permission.WRITE_SECURE_SETTINGS
S am start -a android.settings.SETTINGS > /dev/null; sleep 3; S input keyevent KEYCODE_BACK; sleep 1
status; text=$(shown)
has "coming back it's read again" "bar) went through: yes" "$text"

say "--- sharing, from a page that was left open"
S pm grant $P android.permission.RECORD_AUDIO; clock 123007152026.00 # while the page is open
tap Share; sleep 4; shot 72-share-sheet
S input swipe $((W / 2)) $((H * 60 / 100)) $((W / 2)) $((H * 15 / 100)) 300; sleep 2; shot 72-share-sheet-up
page=$(texts)
for _ in 1 2 3; do [ -n "$(at "Stand-in" "$page")" ] && break; S input swipe $((W / 2)) $((H * 85 / 100)) $((W / 2)) $((H * 45 / 100)) 400; sleep 2; page="$page$(texts)"; [ -n "$(at "Stand-in")" ] && { page="$(texts)"; break; }; done
hasnt "Phone Env itself isn't offered" 'text="Phone Env"' "$page"
xy=$(at "Stand-in" "$page"); [ -n "$xy" ] && S input tap $xy || bad "the stand-in isn't in the share sheet"; sleep 3; shot 73-shared
got=$(S cat /data/data/$KEEP/files/got.txt)
has "the page was from before" "made Dec 30 2026, 14:0" "$text"
has "what arrives was made at the tap" "made Dec 30 2026, 14:1" "$got"
has "and has what changed meanwhile" "microphone" "$(echo "$got" | grep -- "- allowed:")"
hasnt "and nothing private arrived" zebra "$got"
S input keyevent KEYCODE_BACK; sleep 1; home

say "--- copying, from a page that was left open"
status; text=$(shown); has "sharing is counted too" "Share status: once" "$text"
S pm grant $P android.permission.ACCESS_FINE_LOCATION; clock 123007352026.00
before=$(shown); check "the page is from before" "$(made "$text")" "$(made "$before")"
tap Copy; sleep 3; shot 74-copied; text=$(shown); got=$(pasted)
has "what's copied was made at the tap" "made Dec 30 2026, 14:3" "$got"
has "and has what changed meanwhile" "exact location" "$(echo "$got" | grep -- "- allowed:")"
has "copying is counted too" "Share status: 2 times" "$got"
check "the page shows exactly what was copied" "$got" "$text"
hasnt "and nothing private was copied" zebra "$got"
S input keyevent KEYCODE_BACK; home

say "--- an error says where it was"
S am force-stop $P; S "echo garbagegarbagegarbage > $D/databases/\$(ls $D/databases | grep -m1 'db\$'); rm -f $D/databases/*-wal $D/databases/*-shm"
home; sleep 5; status; text=$(shown); echo "$text" | sed -n '/^Problems/,$p' | tee -a "$OUT/result.txt"
has "a broken database shows up" "saved data: " "$text"
has "and that it was reset" "had to start over: yes" "$text"
finish
