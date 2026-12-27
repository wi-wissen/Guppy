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
SEEDS="3584e4 f5821f 1b2b4b e62d42 9141ac 3a944a"
FILES="am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*'"
round() {
    for c in $SEEDS; do
        do_ choose_color --es color $c >/dev/null
        for t in 2 4 6 9; do sleep 2; said=$(a read --es color $c); w=$(grep -oE 'seed [0-9a-f]+ hue [0-9]+' <<<"$said" | grep -oE '[0-9]+$'); g=$(grep -oE 'Android [0-9a-f]+ hue [0-9]+' <<<"$said" | grep -oE '[0-9]+$'); d=$(( (g - w + 540) % 360 - 180 )); [ ${d#-} -lt 15 ] && break; d="$d MISSED"; done
        echo "  $c wanted $w got $g off $d after about $t s, set $(sh_ logcat -d -s ThemeOverlayController:I | grep -c 'allowing color events') times"; sleep 3
    done
}
say "role $ROLE"; do_ choose_picture --es id beach >/dev/null; sleep 6
round; round
say "dark"; do_ dark >/dev/null; sh_ input keyevent HOME; sleep 2; shot home
say crashes; sh_ "logcat -d -b crash -v brief" | grep -A6 wi_wissen | head -20
sh_ "logcat -d -v time -s ThemeOverlayController:I" | grep -E 'olor events|colors received' | cut -c1-140 | tail -60
exit 0
