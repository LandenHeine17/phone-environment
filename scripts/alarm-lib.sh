# Shared by the alarm tests. Sets the emulator up like the phone, with this build updated over the last release.
OLD=$1; NEW=$2; OUT=$3; P=dev.landen.env
mkdir -p "$OUT"
fails=0
say() { echo "$*" | tee -a "$OUT/result.txt"; }
ok() { say "ok    $1"; }
bad() { say "FAIL  $1"; fails=$((fails + 1)); }
check() { if [ "$2" = "$3" ]; then ok "$1"; else bad "$1 (expected '$2', got '$3')"; fi; } # what, expected, got
has() { case "$3" in *"$2"*) ok "$1" ;; *) bad "$1 (no '$2')" ;; esac; } # what, needle, haystack
S() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
alive() { [ "$(timeout 10 adb shell echo yes 2>/dev/null | tr -d '\r')" = yes ] || { say "FAIL  the emulator quit"; tail -20 emulator.log; exit 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
home() { S input keyevent KEYCODE_HOME > /dev/null; sleep 2; }
texts() { S uiautomator dump /data/local/tmp/ui.xml > /dev/null; S cat /data/local/tmp/ui.xml; }
at() { # text, and the page to look on if it was read already
  if [ -n "${2:-}" ]; then echo "$2"; else texts; fi | python3 -c '
import re, sys
want, x = sys.argv[1], sys.stdin.read()
def find(rest):
    return next((n for n in re.findall(r"<node [^>]*>", x) if re.search(r" (?:text|content-desc)=\"" + re.escape(want) + rest + r"\"", n)), None)
n = find("") or find(r"[^\"]*")
if n:
    a, b, c, d = map(int, re.search(r"bounds=\"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n).groups())
    print((a + c) // 2, (b + d) // 2)
' "$1"; }
tap() { local xy; xy=$(at "$1"); if [ -n "$xy" ]; then S input tap $xy; sleep 1.5; else bad "nothing called '$1' to tap"; fi; }
hold() { local xy; xy=$(at "$1"); if [ -n "$xy" ]; then S input swipe $xy $xy 900; sleep 1.5; else bad "nothing called '$1' to hold"; fi; }

# Is the alarm's sound playing (as the phone sees it)? And its screen: on top, or not.
sound() { S dumpsys audio | grep -E "AudioPlaybackConfiguration" | grep -E "state:started" | grep -qE "USAGE_ALARM|USAGE_MEDIA|USAGE_ASSISTANCE_ACCESSIBILITY" && echo playing || echo quiet; }
# Is it still waiting to be turned off? It is while it's silent for a challenge too.
rings() { book | grep -q '"ringing":\[{' && echo on || echo off; }
screen() { S dumpsys activity activities | grep -E "topResumedActivity=" | head -1 | grep -q RingActivity && echo up || echo no; }
awake() { S dumpsys power | grep -oE "mWakefulness=[A-Za-z]+" | head -1 | cut -d= -f2; }
locked() { S dumpsys window policy | grep -m1 -oE "showing=(true|false)" | cut -d= -f2; }
until_is() { local n=$1 want=$2 got=""; shift 2; for _ in $(seq "$n"); do got=$("$@"); [ "$got" = "$want" ] && break; sleep 1; done; echo "$got"; }
next_alarm() { S dumpsys alarm | grep -A3 "Next alarm clock information" | grep -oE "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9:]{8}" | head -1; }
volume() { S cmd media_session volume --stream 4 --get | grep -oE "volume is [0-9]+" | grep -oE "[0-9]+"; }
logged() { adb logcat -d -s EnvAlarms | tr -d '\r' | grep -F "$1" | tail -1; }

DE=/data/user_de/0/$P/files/alarms
# Puts these alarms in (a JSON list) as if they'd been set, with nothing left from before.
alarms() {
  S am force-stop $P; owner=$(S stat -c %u /data/data/$P)
  echo "{\"version\":1,\"alarms\":$1,\"codes\":${2:-[]}}" > alarms.json
  S mkdir -p $DE; adb push alarms.json /data/local/tmp/alarms.json > /dev/null
  S "cp /data/local/tmp/alarms.json $DE/alarms.json; rm -f $DE/alarms-before.json; chown -R $owner:$owner $DE; restorecon -R /data/user_de/0/$P"
  plan
}
plan() { S am broadcast --receiver-foreground -n $P/.alarms.AlarmSystemReceiver -a android.intent.action.MY_PACKAGE_REPLACED > /dev/null; sleep 2; }
book() { S cat $DE/alarms.json; }
clock() { S date "$1" > /dev/null; sleep 1; } # MMDDhhmmYYYY.ss

# Takes the PIN off again.
unlock() {
  for _ in 1 2 3 4; do
    S input keyevent KEYCODE_WAKEUP; S wm dismiss-keyguard; sleep 2; S input text 1234; S input keyevent KEYCODE_ENTER; sleep 4
    [ "$(locked)" = false ] && break
  done
  S locksettings clear --old 1234 > /dev/null
}
# Math problems on the screen.
solve() { # answers whatever is on the screen; $1 = wrong first
  local q a k; q=$(texts | grep -oE 'text="[0-9]+ [+×][^"]*="' | head -1 | sed 's/text="//; s/ ="//')
  a=$(python3 -c "print(eval('''$q'''.replace('×','*')))" 2>/dev/null); [ -z "$a" ] && { bad "no problem on the screen"; return; }
  [ "${1:-}" = wrong ] && a=$((a + 1))
  local page; page=$(texts); for k in $(echo "$a" | grep -o .); do S input tap $(echo "$page" | python3 -c "
import re,sys
n=[m for m in re.findall(r'<node [^>]*>',sys.stdin.read()) if ' text=\"$k\"' in m][-1]
a,b,c,d=map(int,re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n).groups());print((a+c)//2,(b+d)//2)"); sleep 0.4; done
  S input tap $(at Check "$page"); sleep 2
}

setup() {
  adb root > /dev/null; sleep 3; adb wait-for-device
  S settings put system screen_off_timeout 1800000 > /dev/null
  S settings put global auto_time 0 > /dev/null
  S settings put global auto_time_zone 0 > /dev/null
  S cmd alarm set-timezone America/Denver > /dev/null
  adb install -g "$OLD" > /dev/null || { say "FAIL  the old build didn't install"; exit 1; }
  S pm grant $P android.permission.WRITE_SECURE_SETTINGS
  S appops set $P SYSTEM_ALERT_WINDOW allow
  for _ in 1 2 3 4 5; do
    S cmd role add-role-holder android.app.role.HOME $P > /dev/null
    case "$(S cmd role get-role-holders android.app.role.HOME)" in *$P*) break ;; esac; sleep 3
  done
  S cmd notification allow_listener $P/$P.notifications.EnvNotificationListener > /dev/null
  S dumpsys deviceidle whitelist +$P > /dev/null
  home; sleep 5; home
  adb install -r "$NEW" > "$OUT/install.txt" 2>&1; has "installs over the last release" "Success" "$(cat "$OUT/install.txt")"
  home; sleep 6; home
  read -r W H < <(S wm size | tail -1 | sed 's/.*: //; s/x/ /')
}
finish() {
  alive
  say "--- problems"
  adb logcat -d -b crash > "$OUT/crash.txt"
  adb logcat -d | grep -E "EnvAlarms|AndroidRuntime|$P" | tail -300 > "$OUT/log.txt"
  case "$(cat "$OUT/crash.txt")" in *"$P"*) bad "something crashed (crash.txt)" ;; *) ok "nothing crashed" ;; esac
  say "$fails failed"
  exit $((fails > 0))
}
