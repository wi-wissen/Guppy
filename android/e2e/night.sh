#!/usr/bin/env bash
# Trial only: Android's own dark theme from the device owner. Prints what happens; nothing is judged here.
set -uo pipefail
APP=io.github.wi_wissen.goldfish; OUT=$GUPPY_OUT; mkdir -p "$OUT"
sh_() { timeout 60 adb shell "$@" 2>&1 | tr -d '\r'; }
shot() {
    timeout 30 adb exec-out screencap -p > "$OUT/$1.png" || return 0
    python3 -c 'import sys;from PIL import Image;im=Image.open(sys.argv[1]).convert("RGB");im.thumbnail((640,640));im.save(sys.argv[2],quality=55)' "$OUT/$1.png" "$OUT/$1.jpg" 2>/dev/null &&
        base64 -w 4000 "$OUT/$1.jpg" | sed "s/^/PIC $1 /"
}
booted() { local end=$((SECONDS + 240)); timeout 200 adb wait-for-device; until [ "$(sh_ getprop sys.boot_completed)" = 1 ]; do [ $SECONDS -lt $end ] || { echo "NOT BOOTED"; return 1; }; sleep 3; done; }
night() { local what=$1; shift; echo "  $what $*: $(sh_ am broadcast -n $APP/.E2eNightReceiver --es do "$what" "$@" | grep -o 'data=.*')"; }
look() {
    sleep 4
    echo "  -> $1: $(sh_ cmd uimode night) | setting $(sh_ settings get secure ui_night_mode) | config $(sh_ dumpsys activity activities | grep -oE '(night|notnight)' | sort | uniq -c | tr '\n' ' ') | $(sh_ dumpsys uimode | grep -E 'mCarMode|mNightMode=|mAttention|mNightModeLocked|mComputedNight' | tr -s ' \n' ' ')"
}
page() { sh_ am start -a android.intent.action.VIEW -d "http://10.0.2.2:8099/dark.html" >/dev/null; sleep 9; shot "$1-browser"; sh_ am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*' >/dev/null; sleep 4; shot "$1-files"; sh_ input keyevent HOME; sleep 2; shot "$1-home"; }
mkdir -p /tmp/page; cat > /tmp/page/dark.html <<'H'
<!doctype html><meta name="color-scheme" content="light dark"><meta name="viewport" content="width=device-width"><style>body{font:40px sans-serif}p::after{content:"LIGHT"}@media (prefers-color-scheme:dark){p::after{content:"DARK"}}</style><p>The page is 
H
python3 -m http.server 8099 --directory /tmp/page >/dev/null 2>&1 </dev/null & server=$!
trap "kill $server" EXIT
booted; sleep 10
echo "== $(sh_ getprop ro.build.fingerprint), browser: $(sh_ cmd package resolve-activity --brief -a android.intent.action.VIEW -d https://example.org | tail -1)"
timeout 180 adb install -r "$GUPPY_APK" >/dev/null; for i in 1 2 3 4 5 6; do sh_ dpm set-device-owner "$APP/.admin.AdminReceiver" | grep Success && break; sleep 10; done
sh_ settings put system screen_off_timeout 1800000; [ -f "${BRAVE:-}" ] && timeout 300 adb install "$BRAVE" >/dev/null
cat > /tmp/page/dark.html <<'H'
<!doctype html><meta name="color-scheme" content="light dark"><meta name="viewport" content="width=device-width"><style>body{font:40px sans-serif}p::after{content:"LIGHT"}@media (prefers-color-scheme:dark){p::after{content:"DARK"}}</style><p id=p>The page is </p><input autofocus style="font:40px sans-serif"><script>setInterval(()=>document.title=(matchMedia("(prefers-color-scheme:dark)").matches?"now dark ":"now light ")+document.querySelector("input").value,300)</script>
H
sh_ pm grant $APP android.permission.WRITE_SECURE_SETTINGS; night secure --ez on false; night car
sh_ 'echo "chrome --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome'
texts() { sh_ uiautomator dump /sdcard/ui.xml >/dev/null; sh_ cat /sdcard/ui.xml | grep -oE '(text|content-desc)="[^"]*(Halbfertig|now |The page|LIGHT|DARK)[^"]*"' | sort -u | tr '\n' ' '; }
both() { # <name>: what stands there before, in the dark and light again
    echo "  before: $(texts)"; shot "$1-0"
    sh_ logcat -b events -c; night secure; night car; sleep 5; echo "  dark: $(texts)"; shot "$1-1"
    night secure --ez on false; night car; sleep 5; echo "  light: $(texts)"; shot "$1-2"
    sh_ "logcat -b events -d" | grep -E 'relaunch' | grep -v launcher | cut -c1-160 | head -4
}
node() { sh_ uiautomator dump /sdcard/ui.xml >/dev/null; sh_ cat /sdcard/ui.xml | grep -oE '<node [^>]*>' | grep -iE "$1" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'; }
type_it() { # touches the field until the text stands in it
    local at n
    for n in 1 2 3 4 5; do
        at=$(node 'text="cancel"'); [ -z "$at" ] || { sh_ input tap $at; sleep 3; }
        at=$(node 'class="android.widget.EditText"[^>]*bounds="\[[0-9]+,(2[2-9][0-9]|[3-9][0-9][0-9])' ); [ -n "$at" ] || at=$1
        sh_ input tap $at; sleep 3; sh_ input text Halbfertig; sleep 3
        texts | grep -q Halbfertig && { echo "  typed at $at"; return; }
    done; echo "  NOT TYPED"
}
echo "== a page with a half-typed text"
sh_ am start -n com.android.chrome/com.google.android.apps.chrome.Main -a android.intent.action.VIEW -d "http://10.0.2.2:8099/dark.html" >/dev/null; sleep 20
type_it "500 640"; both page
echo "== a new contact with a half-typed name"
sh_ am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact >/dev/null; sleep 8; shot contact-start
type_it "1300 400"; both contact
exit 0
