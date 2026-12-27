#!/usr/bin/env bash
# Trial only: Guppy on the profile of a phone. Prints what it finds and pictures; nothing is judged here.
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
echo '{"version": 1, "room": "e2e", "number": "01"}' | send device.json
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
sizes() { read -r W H <<<"$(sh_ dumpsys window displays | grep -oE 'cur=[0-9]+x[0-9]+' | head -1 | tr -c '0-9\n' ' ')"; }
panel() { words | grep -q 'Automatic rotation\|Auto-rotate\|Dark theme'; }
strip() { sh_ dumpsys window windows | grep -A40 -E 'Window #[0-9]+ .*Guppy top' | grep -E 'frame=|mFrame=|Frames' | head -1 | tr -s ' '; }
edge() { # opens the quick settings from three places of the upper edge
    local x said=""
    for x in $((W / 6)) $((W / 2)) $((W * 5 / 6)); do
        sh_ input swipe $x 2 $x $((H * 2 / 3)) 500; sleep 1
        if panel; then said="$said $x:opens"; else said="$said $x:NOTHING"; fi
        sh_ input keyevent HOME; sleep 1
    done
    sh_ input tap $((W * 5 / 6)) 6; sleep 1; if panel; then said="$said tap:opens"; else said="$said tap:NOTHING"; fi; sh_ input keyevent HOME; sleep 1
    echo "  edge:$said | strip $(strip)"
}
round() { # <name>
    sizes; say "$1, ${W}x$H, cutout $(sh_ dumpsys window displays | grep -oE 'DisplayCutout\{insets=Rect\([^)]*\)' | head -1)"
    sh_ input keyevent HOME; sleep 2; shot "$1-home"; edge
    sh_ input swipe $((W / 2)) 4 $((W / 2)) $((H * 2 / 3)) 500; sleep 2; shot "$1-quick"; sh_ input keyevent HOME; sleep 1
    sh_ input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 6)) 900; sleep 2; shot "$1-all"; words | grep -q 'Search apps' && echo "  all apps: open" || echo "  all apps: NOTHING"
    sh_ input keyevent HOME; sleep 1
}
more() { # <name>
    do_ settings >/dev/null; sleep 3; shot "$1-settings"; sh_ input keyevent HOME; sleep 1
    sh_ am start -n $APP/.FilesActivity >/dev/null; sleep 3; shot "$1-files"; sh_ input keyevent HOME; sleep 1
    do_ lock >/dev/null; sleep 4; shot "$1-lock"; do_ unlock >/dev/null; sleep 3
}
turn() { if [ "$GUPPY_API" -ge 33 ]; then sh_ cmd window user-rotation lock "$1"; else sh_ cmd window set-user-rotation lock "$1"; fi; sleep 4; }
CUT=com.android.internal.display.cutout.emulation
sh_ cmd overlay list | grep "$CUT"
round large; more large; turn 1; round large-wide; more large-wide; turn 0
for cut in tall hole corner; do
    sh_ cmd overlay enable-exclusive --category "$CUT.$cut"; sleep 5; round "$cut"; turn 1; round "$cut-wide"; turn 0
done
sh_ cmd overlay disable "$CUT.corner"; sleep 4
say "one allowed app"
do_ kiosk --es package "$VICTIM" --ei minutes 5; sleep 6; on_top "$VICTIM" && echo "  opened by itself"; shot kiosk-app
do_ kiosk --es package "$VICTIM" --ei minutes 5; sleep 5; on_top "$VICTIM" && echo "  sent again: still in the app"
sh_ am crash --user 0 "$VICTIM"; sh_ "kill -9 \$(pidof $VICTIM)"; sleep 8; on_top HomeActivity && echo "  after a crash: start screen"; shot kiosk-home
do_ kiosk --es package "$VICTIM" --ei minutes 5; sleep 5; on_top HomeActivity && echo "  sent again: still the start screen"
sh_ "kill -9 \$(pidof $APP)"; sleep 15; on_top HomeActivity && echo "  after a crash of Guppy: start screen"; do_ state | grep -o '"lock_task":[0-9]*'
do_ kiosk_end >/dev/null; sleep 3
sh_ wm size 720x1280; sh_ wm density 320; sleep 8
round small; more small; turn 1; round small-wide; turn 0
say "crashes"; sh_ "logcat -d -b crash -v brief" | grep -A6 wi_wissen | head -20
exit 0
