#!/usr/bin/env bash
# The setup with a QR code on an emulator, without the rights ADB gives. Runs after run.sh, which leaves the tablet
# without an owner, or on a fresh emulator. Same variables as run.sh.
#
# Android's own assistant is not part of it: an emulator has none. The debug build opens the page as the
# assistant would, with the bundle of the QR code; everything after that is typed and tapped.
set -uo pipefail

APP=io.github.wi_wissen.goldfish
: "${GUPPY_APK_NEXT:?}"
OUT=${GUPPY_OUT:-e2e-out}
mkdir -p "$OUT"
passed=0 failed=0 complete=
say() { printf '\n== %s\n' "$*"; }
ok() { passed=$((passed + 1)); printf 'ok    %s\n' "$1"; }
bad() { failed=$((failed + 1)); printf 'FAIL  %s\n' "$1"; [ -z "${2:-}" ] || printf '      %s\n' "${2:0:600}"; }
has() { if grep -Eq -- "$3" <<<"$2"; then ok "$1"; else bad "$1" "no match for /$3/ in: $2"; fi; }
sh_() { timeout 60 adb shell "$@" 2>&1 | tr -d '\r'; }
shot() { timeout 30 adb exec-out screencap -p > "$OUT/$1.png" || true; }
until_() { local end=$((SECONDS + $1)); shift; while ! "$@"; do [ $SECONDS -lt $end ] || return 1; sleep 2; done; }
state() { sh_ am broadcast -n $APP/.E2eReceiver --es "do" state | sed -n 's/^Broadcast completed: result=1, data="\(.*\)"$/\1/p'; }
field() { python3 -c 'import json,sys
try: print(json.loads(sys.argv[1]).get(sys.argv[2]))
except ValueError: print("?")' "$(state)" "$1"; }
top() { sh_ dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity:' | head -1; }
on_top() { top | grep -q "$1"; }
# The app locks USB debugging after the setup and at every start; the hook in the debug build opens it again.
# An answer may come before the lock, and then the connection still breaks: ask whether it is over.
opened() { [ "$(field usb_opened)" -ge "${1:-1}" ] 2>/dev/null; }
opened_twice() { opened 2; }
locked_since_start() { [[ "$(field usb)" == "boot=$(field boot) "* ]]; }
# reconnect [condition] [seconds]
reconnect() {
    local try
    for try in 1 2 3; do
        if until_ "${2:-25}" "${1:-opened}"; then
            timeout 30 adb root >/dev/null 2>&1; sleep 2; timeout 60 adb wait-for-device
            return
        fi
        # adb keeps the dead connection ("device offline") and does not notice the new one.
        echo "note  connecting again ($try): $(adb devices | sed -n 2p)"
        adb kill-server; adb start-server >/dev/null 2>&1
    done
    bad "the emulator answers again" "$(adb devices)"; exit 1
}
# find <text>: the middle of what shows this text
find_() {
    sh_ uiautomator dump /sdcard/ui.xml >/dev/null
    sh_ cat /sdcard/ui.xml | python3 -c 'import re,sys,xml.etree.ElementTree as E
text = sys.stdin.read()
try: root = E.fromstring(text[text.index("<?xml"):])
except (ValueError, E.ParseError): sys.exit(1)
for node in root.iter("node"):
    if sys.argv[1] in (node.get("text"), node.get("content-desc")):
        a, b, c, d = map(int, re.findall(r"\d+", node.get("bounds")))
        print((a + c) // 2, (b + d) // 2); sys.exit()
sys.exit(1)' "$1"
}
shows() { find_ "$1" >/dev/null; }
# uiautomator gives up when the screen does not come to rest, so ask more than once.
# After a failure: what uiautomator says and sees.
on_screen() { sh_ "uiautomator dump /sdcard/ui.xml; grep -oE '(text|content-desc)=\"[^\"]+\"' /sdcard/ui.xml | head -30; dumpsys input_method | grep -m1 mInputShown" | sed "s/^/      | /" | cut -c1-200; }
tap() { local at; at=$(find_ "$1" || { sleep 2; find_ "$1"; } || { sleep 4; find_ "$1"; }) || { bad "\"$1\" is on the screen" "$(top)"; on_screen; return 1; }; sh_ input tap "$at"; sleep 1; }
# type_into <label> <text>: as a person does, who waits for the keyboard and looks at what stands there. While the
# keyboard is still starting, Android can deliver a key twice: seen on API 36 with animations as "AABCDE-12345".
keyboard() { sh_ "dumpsys input_method | grep -c 'mInputShown=true'" | grep -qv '^0'; }
type_into() {
    tap "$1" || return
    until_ 10 keyboard; sleep 1
    for _ in 1 2; do
        sh_ input text "$2"; sleep 1
        if shows "$2"; then return; fi
        echo "note  \"$1\" does not hold what was typed, once more"; on_screen
        sh_ "logcat -d -v time | grep 'Timeout waiting for IME' | tail -3"
        sh_ "input keyevent KEYCODE_MOVE_END; input keyevent $(printf 'KEYCODE_DEL %.0s' $(seq 20))"
    done
}
finish_logs() {
    timeout 60 adb logcat -d > "$OUT/logcat-qr.txt" 2>/dev/null
    printf '\nQR setup: %d checks passed, %d failed\n' "$passed" "$failed" | tee "$OUT/summary-qr.txt"
    [ -n "$complete" ] || echo "FAIL  the test did not get to its end"
    [ -n "$complete" ] && [ "$failed" -eq 0 ] || exit 1
}
trap finish_logs EXIT

say "QR setup"
timeout 30 adb root >/dev/null 2>&1; sleep 2; timeout 60 adb wait-for-device
sh_ pm path $APP | grep -q package: || timeout 180 adb install -r "$GUPPY_APK_NEXT" >/dev/null 2>&1
owner() { sh_ dpm set-device-owner "$APP/.admin.AdminReceiver" | grep -q Success; }
# As a tablet that has just read a QR code: Guppy owns it and has none of its rights.
fresh() {
    sh_ cmd appops set $APP PROJECT_MEDIA default
    sh_ cmd appops set $APP MANAGE_EXTERNAL_STORAGE default
    sh_ pm revoke $APP android.permission.WRITE_SECURE_SETTINGS
    sh_ cmd appops set $APP WRITE_SETTINGS default
    sh_ settings delete secure enabled_accessibility_services
    sh_ cmd notification disallow_listener $APP/.notices.NoticeListener
    sh_ rm -f /sdcard/Download/qr.txt
    if until_ 40 owner; then ok "device owner"; else bad "device owner"; exit 1; fi
    sh_ am broadcast -n $APP/.E2eReceiver --es "do" keep_usb >/dev/null
}
fresh

say "A QR code without settings: the tablet waits for the cable"
sh_ am broadcast -n $APP/.E2eQrReceiver >/dev/null
# Android's assistant ends later than that: the home key counts once Guppy is the start screen.
is_home() { sh_ cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | grep -q "^$APP/"; }
until_ 40 is_home
sh_ input keyevent HOME
waits() { on_top HomeActivity && shows "Connect this tablet to the computer"; }
if until_ 40 waits; then ok "Guppy is the start screen and waits"; else bad "Guppy is the start screen and waits" "$(top)"; on_screen; fi
shot qr-0-station
send() { timeout 60 adb shell "content $1 --uri content://$APP.setup/$2" 2>&1; }
echo '{"version": 1, "room": "st", "number": "04"}' | send write device.json
if until_ 30 shows "st-04"; then ok "shows the name the computer has sent"; else bad "shows the name the computer has sent" "$(top)"; on_screen; fi
shot qr-0-station-name
send delete files
if until_ 30 waits; then ok "and waits again when it is taken back"; else bad "and waits again when it is taken back" "$(top)"; on_screen; fi
left=$(send read status </dev/null)
if grep -q '"finished":false' <<<"$left" && ! grep -q device.json <<<"$left"; then ok "nothing of it is left"; else bad "nothing of it is left" "$left"; fi

KEYS=$(mktemp -d)
ssh-keygen -q -t ed25519 -N '' -C goldfish-classroom -f "$KEYS/school"
# made <setup code or ""> <more JSON>: what the website would put into the QR code, see docs/SETUP-PROTOCOL.md.
made() {
    node -e '
const c = require("node:crypto"), z = require("node:zlib"), [school, code, more] = process.argv.slice(1);
const text64 = (parts) => parts.map((it) => it.toString("base64url")).join(".");
const plain = (it) => it.toString("base64").replace(/=+$/, "");
const [admin, main] = ["e2e-password", "e2e-main-password"].map((it) => {
    const salted = c.randomBytes(16);
    return ["pbkdf2-sha256", 600000, plain(salted), plain(c.pbkdf2Sync(it, salted, 600000, 32, "sha256"))].join("$");
});
const files = { "android.json": JSON.stringify({ version: 1, apps: [] }),
    "classroom.json": JSON.stringify({ version: 1, private_key: require("node:fs").readFileSync(school, "utf8") }) };
const text = z.deflateRawSync(JSON.stringify({ ...JSON.parse(more), role: "pupil", admin, main, files }));
if (!code) { console.log("0." + text64([text])); process.exit(); }
const salt = c.randomBytes(16), iv = c.randomBytes(12), key = c.pbkdf2Sync(code, salt, 600000, 32, "sha256");
const cipher = c.createCipheriv("aes-256-gcm", key, iv).setAAD(Buffer.from("guppy-qr-1"));
console.log("1." + text64([salt, iv, Buffer.concat([cipher.update(text), cipher.final(), cipher.getAuthTag()])]));' "$KEYS/school" "$1" "$2"
}
finished() { [ "$(field finished)" = True ]; }
reset_done() { [ "$(field reset_boot)" = "$(field boot)" ] && [ "$(field resetting)" = False ]; }

say "An open code for one tablet: nothing is typed or tapped"
sh_ am broadcast -n $APP/.E2eQrReceiver --es sealed "$(made "" '{"room": "qr", "number": "04", "updates": "testing"}')" >/dev/null
reconnect # the finish locks USB debugging at once
if until_ 60 finished; then ok "takes the configuration over by itself"; else bad "takes the configuration over by itself" "$(top)"; on_screen; shot qr-0-open; exit 1; fi
has "name of the tablet" "$(field name)" '^qr-04$'
has "stays on the test version" "$(field updates)" '^testing$'
sh_ input keyevent HOME
reconnect opened_twice
if until_ 120 reset_done; then ok "the home screen begins with a reset"; else bad "the home screen begins with a reset" "$(state)"; fi
sh_ am broadcast -n $APP/.E2eReceiver --es "do" remove >/dev/null; sleep 5
sh_ "kill -9 \$(pidof $APP)"; sleep 3 # the next one counts from the start how often USB was opened
fresh

say "A sealed code for the whole school"
sealed=$(made ABCDE12345 '{}')
sh_ am broadcast -n $APP/.E2eQrReceiver --es sealed "$sealed" --ez knox true >/dev/null
if until_ 30 shows "Setup code"; then ok "asks for the setup code"; else bad "asks for the setup code" "$(top)"; shot qr-0; exit 1; fi
sh_ input keyevent BACK; sleep 1
if on_top PolicyComplianceActivity; then ok "the back key does not leave it"; else bad "the back key does not leave it" "$(top)"; fi
type_into "Setup code" ABCDE-12345
shot qr-1-code
sh_ input keyevent ENTER
if until_ 40 shows "Room"; then ok "a code for the whole school asks for the room"; else bad "a code for the whole school asks for the room" "$(top)"; on_screen; shot qr-1-place; exit 1; fi
type_into "Room" qr
type_into "Number" 03
shot qr-1-place
sh_ input keyevent ENTER
if until_ 40 shows "This tablet is called qr-03"; then ok "shows the name before it is taken"; else bad "shows the name before it is taken" "$(top)"; on_screen; shot qr-1-name; exit 1; fi
has "takes no rights before that" "$(field missing_rights)" 'project_media.*manage_external_storage'
# Before the finish: the first reset begins as soon as the home screen appears.
adb shell "echo secret > /sdcard/Download/qr.txt"
has "a download is there" "$(sh_ "ls /sdcard/Download/qr.txt")" '^/sdcard/Download/qr.txt$'
tap "Correct"
reconnect # the finish locks USB debugging at once
if until_ 60 finished; then ok "takes the configuration over"; else bad "takes the configuration over" "$(top)"; on_screen; shot qr-2; exit 1; fi
reconnect
has "name of the tablet" "$(field name)" '^qr-03$'
has "Guppy gave itself its rights" "$(field missing_rights)" '^\[\]$'
has "but not the one that needs USB" "$(field secure_settings)" '^False$'
gone() { ! on_top PolicyComplianceActivity; }
if until_ 20 gone; then ok "the page is closed"; else bad "the page is closed" "$(top)"; fi

# The assistant ends with the home screen.
sh_ input keyevent HOME
reconnect opened_twice # the home screen applies the rules once more
if until_ 120 reset_done; then ok "the home screen begins with a reset"; else bad "the home screen begins with a reset" "$(state)"; fi
has "which worked" "$(field reset_failures)" '^\[\]$'
has "and deleted a download" "$(sh_ "ls /sdcard/Download/qr.txt")" 'No such file'

say "The name of the tablet, and nothing else is required"
named() { on_top HomeActivity && shows "qr-03" && shows "Done"; }
if until_ 60 named; then ok "the tablet shows its name"; else bad "the tablet shows its name" "$(top)"; on_screen; shot qr-2-name; fi
if keyboard; then bad "no keyboard lies over it"; shot qr-2-keyboard; else ok "no keyboard lies over it"; fi
has "both switches are off" "$(field missing_switches)" "^\\['remote_control', 'notifications'\\]$"
shot qr-2-name
sh_ input keyevent BACK; sleep 1; sh_ input keyevent HOME; sleep 1
if named; then ok "it stays after back and home"; else bad "it stays after back and home" "$(top)"; on_screen; fi

restart() {
    timeout 60 adb reboot
    sleep 15; timeout 300 adb wait-for-device
    until_ 240 booted
    reconnect locked_since_start 60
}
booted() { [ "$(sh_ getprop sys.boot_completed)" = 1 ]; }
restart
if until_ 180 reset_done; then ok "the reset ran"; else bad "the reset ran" "$(state)"; fi
if until_ 40 named; then ok "and after a restart"; else bad "and after a restart" "$(top)"; on_screen; fi
# It came seconds after the cover of the reset had gone, and lay over the button.
sleep 5
if keyboard; then bad "no keyboard lies over it after a restart"; shot qr-2-keyboard-restart; else ok "no keyboard lies over it after a restart"; fi
tap "Done"
guest() { shows "Guest" || shows "Guest · qr-03"; }
start_screen() { on_top HomeActivity && guest && ! shows "Done"; }
if until_ 40 start_screen; then ok "the start screen"; else bad "the start screen" "$(top)"; on_screen; fi
quiet() { ! shows "Remote control and remote view are off on this tablet." && ! shows "Notifications do not arrive on this tablet."; }
if quiet; then ok "which does not remind of the switches"; else bad "which does not remind of the switches"; on_screen; fi
restart
if until_ 180 reset_done; then ok "the reset ran"; else bad "the reset ran" "$(state)"; fi
if until_ 40 start_screen; then ok "the name is not shown again"; else bad "the name is not shown again" "$(top)"; on_screen; fi

say "The switches follow by hand"
# With the main password, which opens the settings of Android. Both are on the first page.
admin_in() {
    sh_ am start -n $APP/.AdminActivity >/dev/null; until_ 10 keyboard; sleep 1
    sh_ "input text e2e-main-password; input keyevent ENTER"
    until_ 40 shows "Allow"
}
if admin_in; then ok "the device setup offers them"; else bad "the device setup offers them" "$(top)"; on_screen; shot qr-3-admin; fi
tap "Allow"
until_ 20 shows "Guppy: remote control"
shot qr-3-list
tap "Guppy: remote control"
until_ 20 shows "Use Guppy: remote control"
tap "Use Guppy: remote control"
until_ 20 shows "Allow"
shot qr-4-question
tap "Allow"
one_left() { [ "$(field missing_switches)" = "['notifications']" ] && on_top HomeActivity; }
if until_ 30 one_left; then ok "comes back by itself"; else bad "comes back by itself" "$(top) $(state)"; on_screen; fi
admin_in
tap "Allow"
until_ 20 shows "Allow notification access"
shot qr-4-access
tap "Allow notification access"
until_ 20 shows "Allow"
tap "Allow"
complete_() { [ "$(field missing_switches)" = "[]" ] && on_top HomeActivity; }
if until_ 30 complete_; then ok "nothing is missing"; else bad "nothing is missing" "$(top) $(state)"; shot qr-4; fi
echo "      $(state)"
shot qr-5-start

# Lines of a Python test count as checks of this one.
helped() {
    adb forward tcp:47100 tcp:47100 >/dev/null
    local out; out=$(timeout 300 python3 "$(dirname "$0")/classroom.py" "$KEYS/school" qr-03 "$APP" help 2>&1) || true
    printf '%s\n' "$out"
    passed=$((passed + $(grep -c '^ok ' <<<"$out"))); failed=$((failed + $(grep -c '^FAIL ' <<<"$out")))
    grep -q '^ok .*it is back' <<<"$out" || bad "the test of the remote control got to its end" "${out: -400}"
}
say "Watching and remote control after the QR setup"
helped

say "The same after a restart, with a right that got lost"
sh_ cmd appops set $APP PROJECT_MEDIA default
restart
if until_ 180 reset_done; then ok "the reset ran"; else bad "the reset ran" "$(state)"; fi
has "Guppy repaired its rights" "$(field missing_rights)" '^\[\]$'
helped

say "The switch gets lost later"
services=$(sh_ settings get secure enabled_accessibility_services)
sh_ settings delete secure enabled_accessibility_services
sh_ input keyevent HOME
tells() { on_top HomeActivity && shows "Remote control is off on this tablet."; }
if until_ 90 tells; then ok "the start screen says so"; else bad "the start screen says so" "$(top)"; on_screen; fi
if guest; then ok "and stays usable"; else bad "and stays usable"; on_screen; fi
shot qr-6-lost
sh_ settings put secure enabled_accessibility_services "$services"
crash=$(sh_ logcat -d -b crash -v brief)
if grep -q wi_wissen <<<"$crash"; then bad "the app has not crashed"; grep -m1 -B8 -A25 wi_wissen <<<"$crash" | cut -c1-200; else ok "the app has not crashed"; fi
complete=yes
