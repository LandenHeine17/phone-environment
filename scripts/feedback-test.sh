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
note() { S "cmd notification post -t '$1' '$3' '$2'" > /dev/null; sleep 3; } # from com.android.shell, which is part of the phone and has no icon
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
# It can take a while before Android hands a fresh install its notifications.
for _ in 1 2 3 4 5 6; do [ -n "$(db "select id from calendar_ideas where sourcePackage='com.android.shell'")" ] && break; sleep 4; note "Your time zone changed" "You are now in Mountain Standard Time (GMT-07:00)" again$_; done
db "select title, status, reason, score, sourcePackage from calendar_ideas" | sed 's/^/   everything: /' | tee -a "$OUT/result.txt"
waiting | sed 's/^/   old build asks: /' | tee -a "$OUT/result.txt"
was=$(db "select count(*) from calendar_ideas where sourcePackage='com.android.shell' and status='review'")
[ "${was:-0}" -gt 0 ] && ok "build 150 makes plans of it ($was)" || bad "build 150 didn't make a plan of it, so this test shows nothing"
room review; shot 80-old-review
# The real ones come from Android itself, which nothing here can pose as.

S "cmd notification list" | sed 's/^/   posted: /' | tee -a "$OUT/result.txt"
S "cmd notification post -t 'Your time zone changed' dbg1 'You are now in Mountain Standard Time (GMT-07:00)'" | sed 's/^/   as root: /' | tee -a "$OUT/result.txt"
S "su shell cmd notification post -t 'Your time zone changed' dbg2 'You are now in Mountain Standard Time (GMT-07:00)'; echo as shell $?" | sed 's/^/   /' | tee -a "$OUT/result.txt"
S "su shell cmd notification post -S bigtext -t 'Your time zone changed' dbg3 'You are now in Mountain Standard Time (GMT-07:00)'" > /dev/null; sleep 4
S "cmd notification list" | sed 's/^/   posted: /' | tee -a "$OUT/result.txt"
db ".tables" | tee -a "$OUT/result.txt"
db "select packageName, title, source, skippedFromFeed, hadCode, handler from raw_notifications" | sed 's/^/   raw: /' | tee -a "$OUT/result.txt"
db "select title, status, reason, sourcePackage from calendar_ideas" | sed 's/^/   idea: /' | tee -a "$OUT/result.txt"
S am force-stop $P; db "update calendar_ideas set sourcePackage='android', sourceLabel='Android System' where sourcePackage='com.android.shell'"
# A plan an older build took from a shop, and to-dos with only a day, made in Mountain time.
NOW=$(S date +%s)000
db "insert into todos (title,dueAt,hasTime,datePhrase,sourceFeedItemId,sourcePackage,patternKey,origin,status,createdAt,doneAt,dedupeKey,dirty,deleted) values ('Return the library book',$(S "TZ=America/Denver date -d '2026-12-28 23:59:00' +%s")000,0,null,null,null,null,'manual','active',1,null,'z1',0,0)"

say "--- update"
adb install -r "$NEW" > /dev/null
home; sleep 6
say "--- speaking a note"
S pm grant $P android.permission.RECORD_AUDIO
S "cmd speech_recognition help" | head -12 | sed 's/^/   /' | tee -a "$OUT/result.txt"
say "   before: $(S settings get secure voice_recognition_service), on the phone: $(S dumpsys speech_recognition | grep -iE 'default|service' | head -4 | tr '\n' ';')"
S settings put secure voice_recognition_service $CHATS/dev.landen.pretend.Ears
S "cmd speech_recognition set temporary-service 0 $CHATS/dev.landen.pretend.Ears 900000" | tee -a "$OUT/result.txt"
speak() { S settings put global pretend_ears "$1" > /dev/null; S am force-stop $P; S rm -f $D/shared_prefs/feedback_draft.xml; room feedback 5; adb logcat -c; S input tap $(at Talk); }
speak good; sleep 6; shot big-85-heard; page=$(texts)
adb logcat -d -s PretendEars | tr -d '\r' | tail -4 | sed 's/^/   /' | tee -a "$OUT/result.txt"
has "an ordinary recognizer: the words are in the note" "The button is too small" "$page"

dbg() { for a in $CHATS $P; do S appops get $a RECORD_AUDIO | sed "s/^/   $a: /"; S dumpsys package $a | grep -m2 "RECORD_AUDIO: gr"; done | tee -a "$OUT/result.txt"; adb logcat -d | tr -d '\r' | grep -iE "PretendEars|RecognitionServ|SpeechRecog|RECORD_AUDIO|AppOps|PermissionCh" | tail -20 | sed 's/^/   log: /' | tee -a "$OUT/result.txt"; }
dbg
say "--- with the op allowed"
S appops set $CHATS RECORD_AUDIO allow
speak good; sleep 6; has "chats allowed" "The button is too small" "$(texts)"; dbg
S appops set $P RECORD_AUDIO allow
speak good; sleep 6; has "both allowed" "The button is too small" "$(texts)"; dbg
finish
