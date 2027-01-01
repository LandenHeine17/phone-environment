#!/bin/bash
# The notes from December 27 on an emulator: Android's own "Your time zone changed" turning into a plan (first shown
# on build 150, where it happened), times after a time zone change, ads from a shop, and speaking a feedback note to
# recognizers that end badly or not at all.
# Usage: feedback-test.sh old.apk new.apk out-folder
set -u
. "$(dirname "$0")/alarm-lib.sh"
D=/data/data/$P; CHATS=com.groupme.android; SHOP=com.maverik.pretend; PRETEND=$(dirname "$NEW")/pretend
hasnt() { if echo "$3" | grep -qi -- "$2"; then bad "$1 ('$2' is there)"; else ok "$1"; fi; }
db() { S "sqlite3 $D/databases/*.db \"$1\""; }
room() { S am start -n $P/.MainActivity --es $P.SCREEN "$1" > /dev/null; sleep "${2:-4}"; }
note() { S "su shell cmd notification post -t '$1' '$3' '$2'" > /dev/null; sleep 3; } # from com.android.shell, which is part of the phone and has no icon (as root it never arrives)
push() { S "am start-foreground-service -n $SHOP/dev.landen.pretend.Pretend --es do note --es title '$1' --es text '$2' --ei id $3" > /dev/null; sleep 3; }
chat() { S "am start-foreground-service -n $CHATS/dev.landen.pretend.Pretend --es do chat --es title '$1' --ez group $2 --esa lines '$3'" > /dev/null; sleep 3; }
waiting() { db "select title||' ('||sourceLabel||')' from calendar_ideas where status in ('review','checking')"; }

say "--- build 150, where it was seen"
curl -sfL -o v150.apk https://github.com/LandenHeine17/phone-environment/releases/download/v0.1.150/phone-env-150.apk || { bad "build 150 didn't download"; finish; }
LAST=$OLD; OLD=v150.apk; KEEP=$NEW; NEW=$OLD; setup; NEW=$KEEP; OLD=$LAST
adb install -g "$PRETEND/chats.apk" > /dev/null || bad "the pretend chats didn't install"
adb install -g "$PRETEND/shop.apk" > /dev/null || bad "the pretend shop didn't install"
S cmd alarm set-timezone America/Chicago > /dev/null; S date 122722402026.00 > /dev/null
home
note "Your time zone changed" "You are now in Central Standard Time (GMT-06:00)" tz1
S cmd alarm set-timezone America/Denver > /dev/null; sleep 2
note "Your time zone changed" "You are now in Mountain Standard Time (GMT-07:00)" tz2
chat Rover true "Ana: Meeting tomorrow at 7pm in the shop"
db "select title, status, reason, score, sourcePackage from calendar_ideas" | sed 's/^/   everything: /' | tee -a "$OUT/result.txt"
waiting | sed 's/^/   old build asks: /' | tee -a "$OUT/result.txt"
was=$(db "select count(*) from calendar_ideas where sourcePackage='com.android.shell' and status='review'")
[ "${was:-0}" -gt 0 ] && ok "build 150 makes plans of it ($was)" || bad "build 150 didn't make a plan of it, so this test shows nothing"
room review; shot 80-old-review
# The real ones come from Android itself, which nothing here can pose as.
S am force-stop $P; db "update calendar_ideas set sourcePackage='android', sourceLabel='Android System' where sourcePackage='com.android.shell'"
# A plan an older build took from a shop, and to-dos with only a day, made in Mountain time.
NOW=$(S date +%s)000
db "insert into todos (title,dueAt,hasTime,datePhrase,sourceFeedItemId,sourcePackage,patternKey,origin,status,createdAt,doneAt,dedupeKey,dirty,deleted) values ('Return the library book',$(S "TZ=America/Denver date -d '2026-12-28 23:59:00' +%s")000,0,null,null,null,null,'manual','active',1,null,'z1',0,0)"

say "--- update"
# Queryable: a speech app that can't see who is asking refuses the mic. The real ones see every app.
adb install -r --force-queryable "$NEW" > "$OUT/install.txt" 2>&1; has "installs over build 150" "Success" "$(cat "$OUT/install.txt")"
home; sleep 6; room review 5; shot big-81-review
now=$(waiting); echo "$now" | sed 's/^/   now asks: /' | tee -a "$OUT/result.txt"
hasnt "the time zone cards are gone" "Android" "$now"
has "the real plan stayed" "Meeting" "$now"
check "they're under Skipped, with why" "$was" "$(db "select count(*) from calendar_ideas where status='skipped' and sourcePackage='android'")"

say "--- new ones"
n=0; for t in "Mountain Standard Time (GMT-07:00)" "Central Standard Time (GMT-06:00)" "Central Time (UTC-6)" "India Standard Time (GMT+05:30)"; do n=$((n + 1)); note "Your time zone changed" "You are now in $t" new$n; done
note "Clock change" "Clocks moved forward 1 hour. You are now in Mountain Daylight Time (GMT-06:00)" new8
note "Reminder" "Please submit the form by Friday at 5pm" new9
has "they're in the Feed" "Clock change" "$(db "select title from feed_items where packageName='com.android.shell' and isDismissed=0")"
check "nothing from the phone itself asks" 0 "$(db "select count(*) from calendar_ideas where sourcePackage='com.android.shell' and status in ('review','checking') and createdAt > $NOW")"
chat Sam false "Sam: can you join the call tomorrow at 3pm GMT-7?"
check "a friend with a time zone in the message still does, at 3 PM" 15:00 "$(db "select strftime('%H:%M', startAt/1000, 'unixepoch', '-7 hours') from calendar_ideas where sender='Sam' and status='review'")"

say "--- a shop"
push "Hungry?" "Grab a fresh pizza for dinner tonight" 11
push "Dont forget your treat" "You have a free cookie waiting. Pick it up by Sunday" 12
push "Your order is ready" "Pick up your pizza at the counter" 13
check "its ads ask nothing" 0 "$(db "select count(*) from calendar_ideas where sourcePackage='$SHOP' and status in ('review','checking')")"
check "and aren't in the Feed" 0 "$(db "select count(*) from feed_items where packageName='$SHOP' and isDismissed=0 and title <> 'Your order is ready'")"
check "but an order is" 1 "$(db "select count(*) from feed_items where packageName='$SHOP' and isDismissed=0 and title='Your order is ready'")"

say "--- times after the zone changes, with Home open all along"
C=content://com.android.calendar; SYNC="caller_is_syncadapter=true&account_name=test&account_type=LOCAL"
S pm grant $P android.permission.READ_CALENDAR
S "content insert --uri '$C/calendars?$SYNC' --bind _id:i:71 --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:Personal --bind calendar_displayName:s:Personal --bind calendar_color:i:-16023485 --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:1 --bind sync_events:i:1" > /dev/null
S date 122809002026.00 > /dev/null; at3=$(S "TZ=America/Denver date -d '2026-12-28 15:00:00' +%s")000
S "content insert --uri $C/events --bind calendar_id:i:71 --bind title:s:Haircut --bind dtstart:l:$at3 --bind dtend:l:$((at3 + 3600000)) --bind eventTimezone:s:America/Denver" > /dev/null
S am force-stop $P; home; sleep 8; page=$(texts); shot 82-home-mountain
has "Home shows the event in Mountain time" "3:00" "$page"; has "and the to-do is for today" "Today" "$page"
S cmd alarm set-timezone America/Chicago > /dev/null; sleep 6; page=$(texts); shot 83-home-central
has "an hour later on the clock in Lincoln" "4:00" "$page"
line=$(echo "$page" | grep -oE 'text="[^"]*"' | grep -A2 "Return the library book" | tail -n +2 | tr '\n' ' ')
has "a to-do with only a day stays on that day" "Today" "$line"
S cmd alarm set-timezone America/Denver > /dev/null; sleep 6; has "and back again" "3:00" "$(texts)"
room review 4; S cmd alarm set-timezone America/Chicago > /dev/null; sleep 3; page=$(texts)
has "a suggestion too, with Review open: 3 PM in Mountain is 4 PM there" "4 PM" "$page"; has "and 7 PM Lincoln time is 7" "7 PM" "$page"
S cmd alarm set-timezone America/Denver > /dev/null; sleep 1
for r in feed review feedback alarms; do room $r 3; S cmd alarm set-timezone America/Chicago > /dev/null; sleep 2; shot 84-$r; S cmd alarm set-timezone America/Denver > /dev/null; sleep 1; done

say "--- notes that are on GitHub already"
S am force-stop $P; owner=$(S stat -c %u $D)
curl -sf https://api.github.com/repos/LandenHeine17/phone-environment/issues/2 | python3 -c '
import json, sys
body = json.load(sys.stdin)["body"]
sent = [l[2:].strip() for l in body.splitlines() if l.startswith("- ")][0]
note = lambda i, t: {"id": i, "time": i, "text": t, "spoken": False, "mode": "Normal", "screen": "Home", "version": "0.1.1"}
json.dump([note(1798000000002, "A brand new test note"), note(1797970000001, sent)], open("feedback.json", "w"))' || bad "couldn't read an issue from GitHub"
adb push feedback.json /data/local/tmp/feedback.json > /dev/null
S "cp /data/local/tmp/feedback.json $D/files/feedback.json; chown $owner:$owner $D/files/feedback.json; restorecon $D/files/feedback.json"
room feedback 9; page=$(texts)
# GitHub only answers so often per address, and these machines share theirs.
for _ in 1 2 3; do case "$page" in *"already on GitHub"*) break ;; esac; say "   GitHub didn't answer yet"; sleep 60; home; room feedback 9; page=$(texts); done
shot 84-on-github
has "a note from an old issue steps aside" "1 note is already on GitHub. It goes away once it" "$page"
has "and only the new one is left to send" "1 note isn" "$page"

say "--- speaking a note"
S pm grant $P android.permission.RECORD_AUDIO
S "cmd speech_recognition help" | head -12 | sed 's/^/   /' | tee -a "$OUT/result.txt"
say "   before: $(S settings get secure voice_recognition_service), on the phone: $(S dumpsys speech_recognition | grep -iE 'default|service' | head -4 | tr '\n' ';')"
S settings put secure voice_recognition_service $CHATS/dev.landen.pretend.Ears
S "cmd speech_recognition set temporary-service 0 $CHATS/dev.landen.pretend.Ears 900000" | tee -a "$OUT/result.txt"
# One voice box on the phone, and it's the pretend one.
adb uninstall $SHOP > /dev/null
for a in $(S "cmd package query-activities --brief -a android.speech.action.RECOGNIZE_SPEECH" | grep / | sed 's/^ *//; s|/.*||' | sort -u); do [ "$a" = "$CHATS" ] || { say "   voice box of $a off"; S pm disable-user --user 0 "$a" > /dev/null; }; done
BOX="Said in the voice box"
again() { S settings put global pretend_ears "$1" > /dev/null; adb logcat -c; S input tap $(at Talk); }
speak() { S am force-stop $P; S rm -f $D/shared_prefs/feedback_draft.xml $D/shared_prefs/mic_way.xml $D/shared_prefs/phone_ear.xml; room feedback 5; again "$1"; }
speak good; sleep 6; shot big-85-heard; page=$(texts)
adb logcat -d -s PretendEars | tr -d '\r' | tail -4 | sed 's/^/   /' | tee -a "$OUT/result.txt"
has "an ordinary recognizer: the words are in the note" "The button is too small" "$page"
for how in empty nomatch; do
  speak $how; sleep 6; page=$(texts); shot 86-$how
  has "one that ends with nothing ($how): the words it showed are kept" "the button is too small" "$page"
done
speak hang; sleep 3; S input tap $(at "Stop listening"); sleep 6; page=$(texts); shot 87-hang
has "one that never finishes: tap stop and the words are kept" "the button is too small" "$page"
has "and the mic is ready again" 'content-desc="Talk"' "$page"
speak silent; sleep 7; page=$(texts); shot big-88-silent
has "nothing heard, and it never worked here: the voice box opens by itself and its words are in the note" "$BOX" "$page"
speak good; sleep 6; again silent; sleep 5; page=$(texts); shot 88-silent-once
has "nothing heard where it did work: it says so" "catch that" "$page"
has "and offers another way" "Use Android" "$page"
hasnt "without opening it" "$BOX" "$page"
again silent; sleep 7; has "twice in a row: the voice box opens" "$BOX" "$(texts)"
again good; sleep 5; has "and from then on right away" "$BOX $BOX" "$(texts)"
hasnt "without listening here first" "start" "$(adb logcat -d -s PretendEars)"
speak mute; sleep 1; has "one that doesn't answer: you see it's trying" "Getting ready" "$(texts)"
sleep 24; page=$(texts); shot big-89-mute
hasnt "and it doesn't try forever" "Getting ready" "$page"
has "the voice box takes over" "$BOX" "$page"
S pm revoke $CHATS android.permission.RECORD_AUDIO
speak good; sleep 12; shot big-91-no-mic
has "a speech app without the mic: the voice box takes over" "$BOX" "$(texts)"
S pm grant $CHATS android.permission.RECORD_AUDIO
speak good; sleep 6; home; sleep 2; room feedback 4; has "looking at Home for a moment keeps the note you're writing" "The button is too small" "$(texts)"
S am force-stop $P; room feedback 5; has "and so does Android closing the app" "The button is too small" "$(texts)"
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Main > /dev/null; sleep 3; tap "Share status"; sleep 5
texts | python3 -c '
import html,re,sys
for m in re.findall(r" text=\"([^\"]*)\"", sys.stdin.read()):
    t=html.unescape(m)
    if "PHONE ENV STATUS" in t: print(t[t.find("Listening"):][:2200])' | sed 's/^/   /' | tee -a "$OUT/result.txt"
page=$(texts); has "Share status says how listening went" "feedback notes: heard" "$page"; has "and how the notes stand" "feedback notes: 1 not sent, 1 on GitHub waiting for a fix" "$page"; has "and what each recognizer did" "latest try, feedback note" "$page"
finish
