#!/bin/bash
# The Running row, hiding from the phone's own bar, and the hold menu, on an emulator. Updates the last
# release to this build while pretend apps (pretend/) are running, because Android's own snoozing is what
# all of this leans on and a unit test can't say how it behaves.
# Usage: running-test.sh old.apk new.apk out-folder
set -u
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env; PRETEND=$(dirname "$NEW")/pretend
VPN=com.tailscale.ipn; SNAPS=com.snapchat.android; MAPS=dev.landen.pretend.maps; TUNES=dev.landen.pretend.tunes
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
until_is() { local n=$1 want=$2 got=""; shift 2; for _ in $(seq "$n"); do got=$("$@"); [ "$got" = "$want" ] && break; sleep 1; done; echo "$got"; }
# How many of an app's notifications are in the phone's own bar right now.
bar() { S cmd notification list | grep -c "|$1|"; }
pretend() { local app=$1; shift; S "am start-foreground-service -n $app/dev.landen.pretend.Pretend $*" > /dev/null; sleep 2; }
running() { S dumpsys activity services "$1" | grep -c "isForeground=true"; }
D=/data/data/$P
db() { S "sqlite3 $D/databases/*.db \"$1\""; }
card() { db "select isDismissed||'|'||section from feed_items where title='$1'"; }
note() { db "select isDismissed||'|'||section from feed_items where threadKey='$SNAPS|b:status'"; }
# Like a crash: Android starts the app again and reconnects it by itself.
crash() { S kill -9 $(S pidof $P); sleep 3; home; }
later() { S "date @$(($(S date +%s) + $1 * 60))" > /dev/null; S am broadcast -a android.intent.action.TIME_SET > /dev/null; }
# The middle of the first thing on screen with this text.
where() { ui | python3 -c "
import sys,re
t=sys.argv[1]
for m in re.finditer(r'<node [^>]*>', sys.stdin.read()):
    n=m.group(0); a=dict(re.findall(r'([\w-]+)=\"([^\"]*)\"', n))
    if t in (a.get('text'), a.get('content-desc')) or (t.endswith('*') and a.get('text','').startswith(t[:-1])):
        x=list(map(int,re.findall(r'\d+',a['bounds']))); print((x[0]+x[2])//2,(x[1]+x[3])//2); break
" "$1"; }
tap() { local at; at=$(where "$1"); [ -n "$at" ] || { fail "nothing says '$1'"; return 1; }; S input tap $at; sleep 2; }
hold() { local at; at=$(where "$1"); [ -n "$at" ] || { fail "nothing says '$1' to hold"; return 1; }; S input swipe $at $at 900; sleep 2; }
feed() { S am start -n $P/.MainActivity --es $P.SCREEN feed > /dev/null; sleep 4; }
settings() { S am start -n $P/.settings.SettingsActivity --es $P.SETTINGS_PAGE "$1" > /dev/null; sleep 3; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 3; }

adb root > /dev/null; sleep 3; adb wait-for-device
S settings put system screen_off_timeout 1800000 > /dev/null
S svc power stayon true > /dev/null
S settings put global auto_time 0 > /dev/null
S date 121512002026.00 > /dev/null # noon: an hour after 10 PM Wind-down is on and holds the cards back

say "--- the last release, with Snapchat's note already in its Feed"
adb install -g "$OLD" > /dev/null || { fail "the old build didn't install"; exit 1; }
for a in vpn snaps maps tunes; do adb install -g "$PRETEND/$a.apk" > /dev/null || fail "$a didn't install"; done
S cmd role add-role-holder android.app.role.HOME $P > /dev/null
S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
S dumpsys deviceidle whitelist +$P > /dev/null
home; sleep 6
S am force-stop $P; sleep 1
owner=$(S stat -c %u $D)
RULE='v1&#9;r82&#9;com.example.shop&#9;Shop&#9;Kind&#9;Alex&#9;updated location&#9;Quiet&#9;12'
S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><string name=\"learned_rules\">$RULE</string><boolean name=\"haptics\" value=\"false\" /><boolean name=\"voice_twist\" value=\"false\" /><boolean name=\"voice_shake\" value=\"false\" /></map>' > $D/shared_prefs/env_settings.xml; chown $owner:$owner $D/shared_prefs/env_settings.xml; chmod 660 $D/shared_prefs/env_settings.xml; restorecon $D/shared_prefs/env_settings.xml"
home; sleep 4
pretend $SNAPS "--es do service --ez loose true --es title 'Updating messages...'"
pretend $VPN "--es do service --es title VPN --es text Connected"
sleep 2
say "the old build made a card of it: $(card 'Updating messages...')"
# Builds from 102 on already keep the VPN out of the bar and fold Snapchat's note away.
FROM=$(basename "$OLD" .apk); FROM=${FROM##*-}
if [ "$FROM" -ge 102 ]; then WAS_IN_BAR=0; WAS_CARD=""; else WAS_IN_BAR=1; WAS_CARD="1|People"; fi
check "the VPN's place in the phone's bar on build $FROM" $WAS_IN_BAR "$(bar $VPN)"

say "--- update"
adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over the last release" "Success" "$(cat "$OUT/install.txt")"
home
check "the VPN left the phone's bar by itself" 0 "$(until_is 25 0 bar $VPN)"
check "and is still running" 1 "$(running $VPN)"
has "what the Feed learned before is still there" "r82" "$(S cat $D/shared_prefs/env_settings.xml)"
check "Snapchat's note left the cards" "$WAS_CARD" "$(card 'Updating messages...')"
feed; shot 01-running
u=$(ui)
has "it has its own row" 'text="Running"' "$u"
has "with the VPN in it" 'text="Pretend VPN"' "$u"
hasnt "and without Snapchat's note" "Updating messages" "$u"

say "--- directions and music"
pretend $MAPS "--es do directions --es title '400 ft' --es text 'Turn right onto 27th St'"
pretend $TUNES "--es do music --es title 'First song' --es text 'Pretend band'"
sleep 2; shot 02-all-three
u=$(ui)
say "players: $(S dumpsys media_session | grep -E "Sessions Stack|active=|state=|metadata=|listeners?:" | head -12 | tr '\n' ';')"
say "log: $(S logcat -d -s EnvMusic:V MediaSessionService:V | tail -8 | tr '\n' ';')"
has "the next turn" "Turn right onto 27th St" "$u"
has "the song" "First song" "$u"
check "directions stay in the phone's bar" 1 "$(bar $MAPS)"
check "music stays in the phone's bar" 1 "$(bar $TUNES)"
tap Next; has "the buttons work" "Second song" "$(ui)"
tap Pause; has "pause turns into play" 'content-desc="Play"' "$(ui)"
pretend $MAPS "--es do directions --es title '1 mi' --es text 'Turn left onto Vine St'"
has "the turn changes" "Turn left onto Vine St" "$(ui)"

say "--- the switch, from the hold menu"
hold "Pretend VPN"; shot 03-hold-running
t=$(date +%s)
tap "Hide from Samsung*"
check "switched off, it's back in the phone's bar" 1 "$(until_is 20 1 bar $VPN)"; say "that took under $(($(date +%s) - t)) s"
tap "Hide from Samsung*"
check "switched on, it's gone again" 0 "$(until_is 15 0 bar $VPN)"
S input keyevent KEYCODE_BACK; sleep 1
hold "Turn left onto Vine St"; shot 04-hold-directions
has "it says what that costs" "lock screen" "$(ui)"
tap "Hide from Samsung*"
check "directions can be hidden too" 0 "$(until_is 15 0 bar $MAPS)"
S input keyevent KEYCODE_BACK; sleep 1
pretend $MAPS "--es do directions --es title '200 ft' --es text 'Turn right onto O St'"
sleep 4
has "and the turns still arrive here while it's hidden" "Turn right onto O St" "$(ui)"
check "without coming back to the bar" 0 "$(bar $MAPS)"

alive
say "--- over time"
home; later 61; sleep 8
check "an hour later it's hidden again by itself" 0 "$(until_is 15 0 bar $VPN)"
check "and still running" 1 "$(running $VPN)"
pretend $MAPS "--es do stop"
feed; sleep 2; later 6; home; feed; sleep 9
u=$(ui); shot 05-directions-ended
hasnt "directions that ended while hidden leave the row" "Turn right onto O St" "$u"
has "the VPN is still in it" "Pretend VPN" "$u"

say "--- the hold menu, on Snapchat's note"
pretend $SNAPS "--es do stop"
pretend $SNAPS "--es do post --es title 'Updating messages...'"
pretend $SNAPS "--es do post --ei id 6 --es title Alex --es text 'sent you a chat'"
sleep 2
check "it's folded into Noise" "0|Noise" "$(note)"
feed; tap Noise; shot 06-noise
hold "Updating messages..."; shot 07-hold-note
tap Hide; shot 08-hide-choices
has "says what else it would catch" "Messages from people aren" "$(ui)"
tap "Just *"; shot 09-undo
check "it's gone" "1" "$(note | cut -d'|' -f1)"
pretend $SNAPS "--es do post --es title 'Updating messages...'"
pretend $SNAPS "--es do post --ei id 7 --es title Sam --es text 'sent you a chat'"
sleep 2
check "and stays gone" "1" "$(note | cut -d'|' -f1)"
check "Alex's chat is untouched" "0|People" "$(card Alex)"
check "and new ones still arrive" "0|People" "$(card Sam)"
feed; hold Alex; tap Hide; shot 10-hold-chat
S input keyevent KEYCODE_BACK; sleep 1

say "--- marking a card persistent"
pretend $MAPS "--es do post --ei id 9 --es title 'Speed camera watch' --es text 'Watching this road'"
sleep 2
check "it starts as a card" "0" "$(card 'Speed camera watch' | cut -d'|' -f1)"
check "in the phone's bar" 1 "$(bar $MAPS)"
feed; hold "Speed camera watch"; tap Persistent; shot 11-persistent
tap "All of Pretend Maps"
check "the card is gone" "1" "$(card 'Speed camera watch' | cut -d'|' -f1)"
check "and it left the phone's bar" 0 "$(until_is 15 0 bar $MAPS)"
has "it's in Running" "Pretend Maps" "$(ui)"; shot 12-marked
hold "Pretend Maps"; tap "Not persistent*"
check "undoing that brings the card back" "0" "$(until_is 10 0 card 'Speed camera watch' | cut -d'|' -f1)"
check "and the phone's bar" 1 "$(until_is 20 1 bar $MAPS)"

alive
say "--- Settings"
settings HidePanel; shot 13-settings
u=$(ui); has "the switches are there too" "Pretend VPN" "$u"
settings Learned; shot 14-learned
has "and what it learned, in plain words" "status notes" "$(ui)"

say "--- getting them back without Phone Env"
home
S "echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><boolean name=\"on\" value=\"true\" /></map>' > $D/shared_prefs/safe_mode.xml; chown $owner:$owner $D/shared_prefs/safe_mode.xml; chmod 660 $D/shared_prefs/safe_mode.xml; restorecon $D/shared_prefs/safe_mode.xml"
crash
check "safe mode brings the VPN back" 1 "$(until_is 25 1 bar $VPN)"
S rm $D/shared_prefs/safe_mode.xml; crash
check "out of safe mode it's hidden again" 0 "$(until_is 25 0 bar $VPN)"
adb uninstall $P > /dev/null; sleep 2
later 61
check "with Phone Env uninstalled it comes back by itself within the hour" 1 "$(until_is 25 1 bar $VPN)"
check "having run the whole time" 1 "$(running $VPN)"

say "--- problems"
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -iE "$P|AndroidRuntime|Env[A-Z]" | tail -400 > "$OUT/log.txt"
hasnt "nothing crashed" "$P" "$(cat "$OUT/crash.txt")"
say "$fails failed"
exit $((fails > 0))
