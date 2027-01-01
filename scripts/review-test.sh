#!/bin/bash
# The one Review on an emulator. The last release collects suggestions its own way (Review and the Suggested
# part of To-do) from pretend chats, then this build updates it: nothing of yours may get lost, the old
# suggestions are read again, new messages make one card each, and holding a card teaches it.
# Usage: review-test.sh old.apk new.apk out-folder
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env; PRETEND=$(dirname "$NEW")/pretend; CHATS=com.groupme.android
mkdir -p "$OUT"
fails=0
say() { echo "$(date +%T) $*" | tee -a "$OUT/result.txt"; }
fail() { say "FAIL  $*"; fails=$((fails + 1)); }
check() { if [ "$2" = "$3" ]; then say "ok    $1"; else fail "$1 (expected '$2', got '$3')"; fi; }
has() { case "$3" in *"$2"*) say "ok    $1" ;; *) fail "$1 (no '$2')" ;; esac; }
hasnt() { case "$3" in *"$2"*) fail "$1 ('$2' is there)" ;; *) say "ok    $1" ;; esac; }
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
ui() { S "uiautomator dump /sdcard/ui.xml > /dev/null; cat /sdcard/ui.xml"; }
D=/data/data/$P
db() { S "sqlite3 $D/databases/*.db \"$1\""; }
# A few messages in one chat, as that chat's notification. Lines: "Sam: hi,Ana: hello" (no other commas).
chat() { S "am start-foreground-service -n $CHATS/dev.landen.pretend.Pretend --es do chat --es title '$1' --ez group $2 --esa lines '$3'" > /dev/null; sleep 3; }
# The middle of the first thing on screen with this text ("abc*" = starts with abc).
where() { ui | python3 -c "
import sys,re,html
t=sys.argv[1]
for m in re.finditer(r'<node [^>]*>', sys.stdin.read()):
    a=dict(re.findall(r'([\w-]+)=\"([^\"]*)\"', m.group(0))); s=html.unescape(a.get('text','')); d=html.unescape(a.get('content-desc',''))
    if t in (s,d) or (t.endswith('*') and s.startswith(t[:-1])):
        x=list(map(int,re.findall(r'\d+',a['bounds']))); print((x[0]+x[2])//2,(x[1]+x[3])//2); break
" "$1"; }
tap() { local at; at=$(where "$1"); [ -n "$at" ] || { fail "nothing says '$1'"; return 1; }; S input tap $at; sleep 2; }
hold() { local at; at=$(where "$1"); [ -n "$at" ] || { fail "nothing says '$1' to hold"; return 1; }; S input swipe $at $at 900; sleep 2; }
# Presses an answer on the card with this title: the nearest one of that name below it, scrolling down from the top until all of it shows.
answer() {
  local at i; [ -n "$1" ] || { fail "no card to answer with '$2'"; return 1; }
  for i in 1 2 3; do S input swipe 540 700 540 2000 200; done; sleep 2
  for i in $(seq 9); do
    at=$(ui | python3 -c "
import sys,re,html
card,b=sys.argv[1:]; top=None; found=[]
for m in re.finditer(r'<node [^>]*>', sys.stdin.read()):
    a=dict(re.findall(r'([\w-]+)=\"([^\"]*)\"', m.group(0))); s=html.unescape(a.get('text',''))
    x=list(map(int,re.findall(r'\d+',a.get('bounds',''))))
    if s==card: top=x[1]
    elif s==b: found.append(x)
found=[x for x in found if top is not None and x[1]>top and x[3]<2150 and x[3]-x[1]>30]
if found: x=min(found,key=lambda x:x[1]); print((x[0]+x[2])//2,(x[1]+x[3])//2)
" "$1" "$2")
    [ -n "$at" ] && { S input tap $at; sleep 2; return 0; }
    S input swipe 540 1500 540 1100 600; sleep 1
  done
  fail "no '$2' on '$1'"; return 1
}
review() { S am start -n $P/.MainActivity --es $P.SCREEN review > /dev/null; sleep 4; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
S settings put global auto_time 0 > /dev/null
S settings put global auto_time_zone 0 > /dev/null
S cmd alarm set-timezone America/Chicago > /dev/null
S setprop persist.sys.timezone America/Chicago
S date 121512002026.00 > /dev/null # Tuesday noon

say "--- the last release collects suggestions"
adb install -g "$OLD" > /dev/null || { fail "the old build didn't install"; exit 1; }
adb install -g "$PRETEND/chats.apk" > /dev/null || { fail "the pretend chats didn't install"; exit 1; }
for _ in 1 2 3 4 5; do
  S cmd role add-role-holder android.app.role.HOME $P > /dev/null
  case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
done
S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
S dumpsys deviceidle whitelist +$P > /dev/null
# The five calendars it may write to, the way a sync app makes them.
C=content://com.android.calendar; SYNC="caller_is_syncadapter=true&account_name=test&account_type=LOCAL"
n=70; for c in "Personal" "Clubs & Activities"; do n=$((n + 1)); S "content insert --uri '$C/calendars?$SYNC' --bind _id:i:$n --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:'$c' --bind calendar_displayName:s:'$c' --bind calendar_color:i:-16023485 --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:1 --bind sync_events:i:1"; done
home; sleep 6
chat Alex false "Alex: great workday today everyone,Alex: the meeting was so long lol"
chat Rover true "Ana: Meeting tomorrow at 7pm in the shop"
chat Rover2 true "Ben: Can everyone send me their shirt size by Friday?"
chat Jo false "Jo: ugh i have a final tomorrow"
sleep 3
say "waiting in the old build's Review: $(db "select count(*) from calendar_ideas where status='review'"), under Suggested in To-do: $(db "select count(*) from todos where status='suggested'")"
db "select kind||': '||title from calendar_ideas where status='review'" | sed 's/^/   /' | tee -a "$OUT/result.txt"
db "select 'suggested: '||title from todos where status='suggested'" | sed 's/^/   /' | tee -a "$OUT/result.txt"
review; shot 90-old-review
S am force-stop $P; sleep 1
db "insert into todos (title,dueAt,hasTime,datePhrase,sourceFeedItemId,sourcePackage,patternKey,origin,status,createdAt,doneAt,dedupeKey,dirty,deleted) values ('Buy batteries',null,0,null,null,null,null,'manual','active',1,null,'manual|1|x',1,0)"
db "insert into todo_patterns (patternKey,accepted,dismissed) values ('com.example|pay',0,3)"
WAS=$(db "select count(*) from todos where status='active'")

say "--- update"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over the last release" "Success" "$(cat "$OUT/install.txt")"
home; sleep 6; review; sleep 3; shot big-91-review-after-update
check "your own to-dos are all there" "$WAS" "$(db "select count(*) from todos where status='active'")"
check "no suggestions are left on To-do" 0 "$(db "select count(*) from todos where status='suggested'")"
check "what it learned before is kept" 1 "$(db "select count(*) from todo_patterns where patternKey='com.example|pay'")"
waiting=$(db "select title from calendar_ideas where status='review'")
echo "$waiting" | sed 's/^/   now waiting: /' | tee -a "$OUT/result.txt"
has "the real plan is still there" "Meeting" "$waiting"
has "and the real ask" "Send Ben" "$waiting"
hasnt "talk about a final isn't" "Final" "$waiting"
hasnt "nor a workday that's over" "orkday" "$waiting"
check "one card for each" 2 "$(db "select count(*) from calendar_ideas where status='review'")"

say "--- new messages"
chat Mom false "Mom: did you eat today,Mom: Dinner Sunday at 6?"
chat "Climbing Club" true "Paige: gym was packed today,Paige: Practice tomorrow at 5pm"
chat Tyler false "Tyler: yo you wanna get tacos,Me: yeah when,Tyler: tomorrow at 7"
chat Jay false "Jay: we are out of milk,Jay: can you grab some on your way back"
chat Rover true "Ana: Meeting tomorrow at 7pm in the shop,Ana: actually 8pm"
review; shot big-92-review
page=$(ui)
has "it says how many" "6 waiting" "$page"
check "the new time changed the card" 1 "$(db "select count(*) from calendar_ideas where title like '%Meeting' and status='review' and strftime('%H:%M', startAt/1000, 'unixepoch', '-6 hours')='20:00'")"
check "tacos came together from three messages" 1 "$(db "select count(*) from calendar_ideas where title like 'Taco%' and status='review' and startAt is not null")"

say "--- one tap"
tap "Practice*" || tap "Climbing Club – Practice"; shot big-93-chat-open
has "a tap shows the chat" "gym was packed today" "$(ui)"
card=$(db "select title from calendar_ideas where title like '%Practice' and status='review'")
hold "$card"; shot 94-hold
has "holding asks what to change" "What should I suggest less or more?" "$(ui)"
tap "In your own words"; S input text "dont%srecommend%sstuff%slike%sthis"; sleep 2; shot big-95-explain
page=$(ui)
has "it says back what it understood" "Never suggest practice announcements from Climbing Club." "$page"
S input keyevent KEYCODE_BACK > /dev/null; sleep 1
tap Save; sleep 1; shot big-96-explained
check "the card is put away" 0 "$(db "select count(*) from calendar_ideas where title like '%Practice' and status='review'")"
chat "Climbing Club" true "Paige: Practice Thursday at 5pm"
check "and the next one like it doesn't ask" 0 "$(db "select count(*) from calendar_ideas where title like '%Practice' and status='review'")"
chat Rover2 true "Ben: Practice Thursday at 6pm in the gym"
check "another chat still does" 1 "$(db "select count(*) from calendar_ideas where title like '%Practice' and status='review'")"

review
milk=$(db "select title from calendar_ideas where status='review' and kind='task' and title like '%milk%'")
answer "$milk" "To-do"; sleep 1
check "To-do puts it on your list" 1 "$(db "select count(*) from todos where status='active' and title='$milk'")"
review
dinner=$(db "select title from calendar_ideas where status='review' and title like '%Dinner%'")
answer "$dinner" "Calendar"; sleep 2; shot 97-added
has "Calendar puts it on your calendar" "Dinner" "$(S "content query --uri $C/events --projection title")"
review; meeting=$(db "select title from calendar_ideas where status='review' and title like '%Meeting'")
answer "$meeting" "No"; shot big-98-no
has "No says what it did" "No more meeting announcements from Rover" "$(ui)"
tap Undo; sleep 1
check "and Undo brings it back" 1 "$(db "select count(*) from calendar_ideas where title like '%Meeting' and status='review'")"

S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Learned > /dev/null; sleep 3; shot big-99-learned
has "Settings lists what you explained" "Never suggest practice announcements from Climbing Club." "$(ui)"
S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE Plans > /dev/null; sleep 3; shot 99-settings
home; shot 99-home
S am start -n $P/.MainActivity --es $P.SCREEN home > /dev/null
read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
home; S input swipe $((W * 25 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 250; sleep 4; shot 99-todo
page=$(ui); has "To-do shows your list" "Buy batteries" "$page"; hasnt "with no Suggested part" "Suggested" "$page"

alive
say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -400 > "$OUT/log.txt"
case "$(cat "$OUT/crash.txt")" in *"$P"*) say "FAIL  something crashed (crash.txt)"; fails=$((fails + 1)) ;; *) say "ok    nothing crashed" ;; esac
say "$fails failed"
exit $((fails > 0))
