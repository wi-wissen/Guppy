#!/usr/bin/env bash
# Trial only: which way leads to the chosen accent colour in other apps. Prints what it finds and pictures; nothing is judged here.
set -uo pipefail
APP=io.github.wi_wissen.goldfish; OUT=$GUPPY_OUT; mkdir -p "$OUT"; KEYS=$(mktemp -d); trap 'rm -rf "$KEYS"' EXIT
sh_() { timeout 60 adb shell "$@" 2>&1 | tr -d '\r'; }
shot() {
    timeout 30 adb exec-out screencap -p > "$OUT/$1.png" || return 0
    python3 -c 'import sys;from PIL import Image;im=Image.open(sys.argv[1]).convert("RGB");im.thumbnail((640,640));im.save(sys.argv[2],quality=60)' "$OUT/$1.png" "$OUT/$1.jpg" 2>/dev/null &&
        base64 -w 4000 "$OUT/$1.jpg" | sed "s/^/PIC $1 /"
}
do_() { local c=$1; shift; sh_ am broadcast -n $APP/.E2eReceiver --es do "$c" "$@" | sed -n 's/^Broadcast completed: result=1, data="\(.*\)"$/\1/p'; }
until_() { local end=$((SECONDS + $1)); shift; while ! "$@"; do [ $SECONDS -lt $end ] || { echo "  NOT: $*"; return 1; }; sleep 2; done; }
booted() { [ "$(sh_ getprop sys.boot_completed)" = 1 ]; }
on_top() { sh_ dumpsys activity activities | grep -E 'ResumedActivity' | head -1 | grep -q "$1"; }
words() { sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml"; }
say() { printf '\n== %s\n' "$*"; }
timeout 200 adb wait-for-device; until_ 240 booted; timeout 30 adb root >/dev/null; sleep 2; timeout 60 adb wait-for-device; sleep 8
say "setup $(sh_ getprop ro.build.fingerprint) $(sh_ wm size) $(sh_ wm density)"
timeout 180 adb install -r "$GUPPY_APK" >/dev/null
for _ in 1 2 3 4 5 6; do sh_ dpm set-device-owner "$APP/.admin.AdminReceiver" | grep Success && break; sleep 10; done
sh_ cmd appops set $APP PROJECT_MEDIA allow; sh_ cmd appops set $APP MANAGE_EXTERNAL_STORAGE allow; sh_ pm grant $APP android.permission.WRITE_SECURE_SETTINGS
send() { timeout 60 adb shell "content write --uri content://$APP.setup/$1"; }
VICTIM=com.android.chrome
echo "{\"version\": 1, \"room\": \"e2e\", \"number\": \"01\", \"role\": \"$ROLE\"}" | send device.json
echo '{"version": 1, "password": "e2e-password"}' | send admin.json
echo '{"version": 1, "wifi": {"ssid": "AndroidWifi", "password": ""}}' | send network.json
printf '{"version": 1, "kiosk": {"enabled": false, "packages": ["%s"]}}' "$VICTIM" | send android.json
ssh-keygen -q -t ed25519 -N '' -C goldfish-classroom -f "$KEYS/school"
python3 -c 'import json,sys; print(json.dumps({"version": 1, "private_key": open(sys.argv[1]).read()}))' "$KEYS/school" | send classroom.json
echo '{"version": 1, "services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://10.0.2.2:8765/", "personal": true}]}]}' | send netdrives.json
sh_ am start -n $APP/.HomeActivity >/dev/null; sleep 4; shot 0-setup
do_ keep_usb >/dev/null; sh_ am broadcast -n "$APP/.setup.FinishReceiver" | tail -1
sleep 25; for _ in 1 2 3 4 5 6 7 8; do timeout 30 adb root >/dev/null 2>&1; [ -n "$(do_ state)" ] && do_ state | grep -q '"resetting":false' && break; sleep 10; done
until_ 60 on_top FilesActivity; sleep 2; shot 0-sign-in; sh_ input tap 20 500; sleep 2; sh_ input keyevent HOME; sleep 3
do_ desktop --ez on false >/dev/null

a() { sh_ am broadcast -n $APP/.E2eAccentReceiver --es do "$1" "${@:2}" | grep -o 'data=.*'; }
setting() { sh_ settings get secure theme_customization_overlay_packages; }
colors() { local want=$1; sleep "${2:-10}"; echo "     $(a read --es color "$want")"; echo "     setting: $(setting)"; }
post() { sh_ "cmd notification post -t 'Internet ist gesperrt' guppy-$1 'von der Lehrkraft'"; }
bar() { sleep 3; shot "$1"; echo "  $1: disabled $(sh_ dumpsys statusbar | grep -E 'mDisabled1=|mDisabled2=' | head -2 | tr -s ' \n' ' ')"; }
say "role $ROLE"; post 1; post 2; sh_ input keyevent HOME; bar home
FILES="am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*'"
sh_ "$FILES" >/dev/null; bar app; sh_ input keyevent HOME
do_ kiosk --es package com.android.chrome --ei minutes 5 >/dev/null; sleep 6; bar kiosk; do_ kiosk_end >/dev/null; sleep 3
if [ "$ROLE" = teacher ]; then
    # Are the two halves of the edge two things? What a swipe from the top edge of a teacher's tablet opens.
    for x in 400 2200; do sh_ input swipe $x 2 $x 900 400; sleep 2; shot "swipe-$x"; sh_ cmd statusbar collapse; sleep 1; done
fi
m() { sh_ am broadcast -n $APP/.E2eMarksReceiver --es do "$1" "${@:2}" | grep -oE 'data=.*' | cut -c1-900; }
if [ "$ROLE" = pupil ]; then
    say "own signs beside the clock"
    sh_ input keyevent HOME; sleep 2; m show; sleep 1; shot marks-home; m show --ez pill false >/dev/null; sleep 1; shot marks-home-grey
    m show >/dev/null; sh_ "$FILES" >/dev/null; sleep 4; m measure; shot marks-app-light
    do_ choose_color --es color e62d42 >/dev/null; sh_ am broadcast -n $APP/.E2eNightReceiver >/dev/null 2>&1
    sh_ am start -n com.android.chrome/com.google.android.apps.chrome.Main -a android.intent.action.VIEW -d 'data:text/html,<body style=background:black>' >/dev/null; sleep 6; m measure; shot marks-chrome
    say "full screen: the lock page hides the bars"
    do_ lock >/dev/null; sleep 4; m measure; shot marks-full; m show; do_ unlock >/dev/null; sleep 3; m measure
    say "an app that hides the bars: the camera"
    sh_ am start -a android.media.action.STILL_IMAGE_CAMERA >/dev/null; sleep 8; m measure; shot marks-camera; sh_ input keyevent HOME; sleep 2
    say "only certain apps"
    do_ kiosk --es package com.android.chrome --ei minutes 5 >/dev/null; sleep 6; m measure; shot marks-kiosk; do_ kiosk_end >/dev/null; sleep 3
    for cut in tall corner; do
        sh_ cmd overlay enable-exclusive --category "com.android.internal.display.cutout.emulation.$cut"; sleep 5; sh_ input keyevent HOME; sleep 2; say "cutout $cut"; m show; sleep 1; shot "marks-$cut"
        sh_ cmd window user-rotation lock 1; sleep 5; m measure; m show; sleep 1; shot "marks-$cut-turned"; sh_ cmd window user-rotation lock 0; sleep 4
    done
    sh_ cmd overlay disable com.android.internal.display.cutout.emulation.corner; sleep 4
    say "touch goes through, and a clean picture"
    sh_ input keyevent HOME; sleep 1; m show >/dev/null; m hide; shot marks-gone
    say "after a crash of Guppy"; m show >/dev/null; sh_ "kill -9 \$(pidof $APP)"; sleep 15; m measure; shot marks-crash
fi
p() { sh_ am broadcast -n $APP/.E2eStripReceiver --es do "${1:-state}" | grep -oE 'data=.*' | cut -c1-420; }
read -r W H <<<"$(sh_ dumpsys window displays | grep -oE 'cur=[0-9]+x[0-9]+' | head -1 | tr -c '0-9\n' ' ')"
pull() { sh_ input swipe "$1" 3 "$1" $((H / 2)) 500; sleep 1; }
typed() { sh_ uiautomator dump /sdcard/ui.xml >/dev/null; sh_ cat /sdcard/ui.xml | grep -oE 'text="[^"]*(Halb|GUPPY)[^"]*"' | sort -u | tr '\n' ' '; }
over() { # <name>: from the left, back; from the right, beside; home; screen off
    echo "  $1 at first: $(p)"
    pull 300; echo "  left: $(p)"; shot "strip-$1-left"; sh_ input keyevent BACK; sleep 1; echo "  after back: $(p) | $(typed)"
    pull $((W - 300)); echo "  right: $(p)"; shot "strip-$1-right"; sh_ input tap $((W / 2)) $((H * 3 / 4)); sleep 1; echo "  after a tap beside it: $(p) | $(typed)"
}
say "a strip above every app, $W x $H"; p on
sh_ input keyevent HOME; sleep 2; over home
say "over a foreign app with a half-typed name"
sh_ am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact >/dev/null; sleep 8
node() { sh_ uiautomator dump /sdcard/ui.xml >/dev/null; sh_ cat /sdcard/ui.xml | grep -oE '<node [^>]*>' | grep -iE "$1" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'; }
at=$(node 'text="cancel"'); [ -z "$at" ] || { sh_ input tap $at; sleep 3; }
at=$(node 'EditText'); [ -z "$at" ] || sh_ input tap $at; sleep 3; sh_ input text Halbfertig; sleep 2; echo "  typed: $(typed)"
sh_ logcat -b events -c; over app
echo "  life of the app meanwhile: $(sh_ 'logcat -b events -d' | grep -E 'wm_(on_paused|on_stop|relaunch|on_resume)' | grep -v goldfish | cut -c34-150 | head -6 | tr '\n' ';')"
say "only certain apps, in lock task"
do_ kiosk --es package com.android.chrome --ei minutes 5 >/dev/null; sleep 7; echo "  lock task: $(do_ state | grep -o '"lock_task":[0-9]*')"; over kiosk; do_ kiosk_end >/dev/null; sleep 4
say "bars hidden: camera, then the lock page"
sh_ am start -a android.media.action.STILL_IMAGE_CAMERA >/dev/null; sleep 9; echo "  camera: $(p)"; shot strip-camera; sh_ input keyevent HOME; sleep 2
do_ lock >/dev/null; sleep 4; echo "  lock page: $(p)"; do_ unlock >/dev/null; sleep 4; echo "  after it: $(p)"
say "a hand-made full screen: the bars of the app in front hidden by policy"
sh_ settings put global policy_control "immersive.status=com.android.chrome" ; sh_ am start -n com.android.chrome/com.google.android.apps.chrome.Main >/dev/null; sleep 5; echo "  $(p)"; sh_ settings delete global policy_control
say "with the screen keyboard, and Android's own shade stays closed"
sh_ input keyevent HOME; sleep 1; p off; sh_ input swipe 300 3 300 900 400; sleep 2; shot strip-off; sh_ dumpsys window | grep mCurrentFocus | head -1
sh_ dumpsys notification --noredact | grep -E 'guppy-[12]' | head -4
exit 0
