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
reconnect() {
    answers() { [ -n "$(state)" ]; }
    sleep 12
    local try
    for try in 1 2 3; do
        if until_ 25 answers; then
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
sh_ cmd appops set $APP PROJECT_MEDIA default
sh_ cmd appops set $APP MANAGE_EXTERNAL_STORAGE default
sh_ pm revoke $APP android.permission.WRITE_SECURE_SETTINGS
sh_ rm -f /sdcard/Download/qr.txt
owner() { sh_ dpm set-device-owner "$APP/.admin.AdminReceiver" | grep -q Success; }
if until_ 40 owner; then ok "device owner"; else bad "device owner"; exit 1; fi
sh_ am broadcast -n $APP/.E2eReceiver --es "do" keep_usb >/dev/null

# What the website would put into the QR code, see docs/SETUP-PROTOCOL.md.
sealed=$(node -e '
const c = require("node:crypto"), z = require("node:zlib");
const salt = c.randomBytes(16), iv = c.randomBytes(12), key = c.pbkdf2Sync("ABCDE12345", salt, 600000, 32, "sha256");
const files = { "admin.json": JSON.stringify({ version: 1, password: "e2e-password" }) };
const cipher = c.createCipheriv("aes-256-gcm", key, iv).setAAD(Buffer.from("guppy-qr-1"));
const text = z.deflateRawSync(JSON.stringify({ room: "qr", role: "pupil", files }));
const data = Buffer.concat([cipher.update(text), cipher.final(), cipher.getAuthTag()]);
console.log(["1", ...[salt, iv, data].map((it) => it.toString("base64url"))].join("."));')
sh_ am broadcast -n $APP/.E2eQrReceiver --es sealed "$sealed" >/dev/null
if until_ 30 shows "Setup code"; then ok "asks for the setup code"; else bad "asks for the setup code" "$(top)"; shot qr-0; exit 1; fi
sh_ input keyevent BACK; sleep 1
if on_top PolicyComplianceActivity; then ok "the back key does not leave it"; else bad "the back key does not leave it" "$(top)"; fi
type_into "Setup code" ABCDE-12345
type_into "Number" 03
shot qr-1-code
sh_ input keyevent ENTER
if until_ 40 shows "This tablet is called qr-03"; then ok "shows the name before it is taken"; else bad "shows the name before it is taken" "$(top)"; on_screen; shot qr-1-name; exit 1; fi
tap "Correct"
if until_ 40 shows "Open setting"; then ok "asks for the access to all files"; else bad "asks for the access to all files" "$(top)"; on_screen; shot qr-2; exit 1; fi
has "not finished without it" "$(field finished)" False
shot qr-2-files
tap "Open setting"
until_ 20 shows "Allow access to manage all files"
shot qr-3-android
# Before the finish: the first reset begins as soon as the page has closed.
adb shell "echo secret > /sdcard/Download/qr.txt"
has "a download is there" "$(sh_ "ls /sdcard/Download/qr.txt")" '^/sdcard/Download/qr.txt$'
tap "Allow access to manage all files"
sh_ input keyevent BACK
finished() { [ "$(field finished)" = True ]; }
reconnect # the finish locks USB debugging at once
if until_ 60 finished; then ok "finishes by itself on the way back"; else bad "finishes by itself on the way back" "$(top)"; shot qr-4; exit 1; fi
reconnect
has "name of the tablet" "$(field name)" '^qr-03$'
gone() { ! on_top PolicyComplianceActivity; }
if until_ 20 gone; then ok "the page is closed"; else bad "the page is closed" "$(top)"; fi

# The assistant ends with the start screen.
sh_ input keyevent HOME
reconnect
reset_done() { [ "$(field reset_boot)" = "$(field boot)" ] && [ "$(field resetting)" = False ]; }
if until_ 120 reset_done; then ok "the start screen begins with a reset"; else bad "the start screen begins with a reset" "$(state)"; fi
has "which worked" "$(field reset_failures)" '^\[\]$'
has "and deleted a download" "$(sh_ "ls /sdcard/Download/qr.txt")" 'No such file'
if until_ 30 on_top HomeActivity; then ok "start screen in front"; else bad "start screen in front" "$(top)"; fi
echo "      $(state)"
sleep 2; shot qr-5-start
complete=yes
