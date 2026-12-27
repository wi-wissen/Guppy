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

a() { sh_ am broadcast -n $APP/.E2eAccentReceiver --es do "$1" "${@:2}" | grep -o 'data=.*'; }
setting() { sh_ settings get secure theme_customization_overlay_packages; }
colors() { local want=$1; sleep "${2:-10}"; echo "     $(a read --es color "$want")"; echo "     setting: $(setting)"; }
SEEDS="3584e4 f5821f 1b2b4b e62d42 9141ac 3a944a"
FILES="am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*'"
say "at first: $(setting)"
say "A: what Guppy does today, the drawn picture"
for c in $SEEDS; do echo "  $c: $(a look --es color $c --es picture tones)"; colors $c; done
say "A: what Guppy does today, a photo and a chosen colour"
echo "  $(a look --es color e62d42 --es picture beach)"; colors e62d42
say "B: a picture of one colour, home and lock"
for c in $SEEDS; do echo "  $c: $(a plain --es color $c)"; colors $c; done
shot b-home; sh_ "$FILES" >/dev/null; sleep 5; shot b-files; sh_ input keyevent HOME; sleep 2
say "B: while an app is in front"
sh_ "$FILES" >/dev/null; sleep 4; a plain --es color 3a944a; colors 3a944a; shot b-files-green
sh_ input keyevent HOME; sleep 2
say "B: the photo first for the lock screen, then one colour for the home screen"
a photo --ei which 2; sleep 4; a plain --es color 9141ac --ei which 1; colors 9141ac
say "B: does the colour show anywhere"
a plain --es color e62d42; sleep 8
for it in window_animation_scale transition_animation_scale animator_duration_scale; do sh_ settings put global $it 10; done
sh_ "$FILES" >/dev/null & for n in 1 2 3 4; do shot b-open-$n; done; wait; sleep 5
sh_ input keyevent HOME; for n in 1 2 3 4; do shot b-close-$n; done; sleep 4
sh_ input keyevent APP_SWITCH; sleep 6; shot b-recents; sh_ input keyevent HOME; sleep 5
for it in window_animation_scale transition_animation_scale animator_duration_scale; do sh_ settings put global $it 0; done
a photo --ei which 2; sleep 3; a plain --es color e62d42 --ei which 1; sleep 5
sh_ locksettings set-disabled false; sh_ locksettings set-pin 1234; sh_ cmd statusbar collapse; sh_ input keyevent SLEEP; sleep 3; sh_ input keyevent WAKEUP; sleep 4; shot b-lock
sh_ input keyevent MENU; sleep 2; sh_ input text 1234; sh_ input keyevent ENTER; sleep 3; sh_ locksettings clear --old 1234; sleep 2; sh_ input keyevent HOME; sleep 3; shot b-after-lock
echo "  after the screen was off:"; colors e62d42 2
say "B: after a restart"
sh_ "sync"; adb reboot; sleep 25; timeout 200 adb wait-for-device; until_ 200 booted; sleep 40; timeout 30 adb root >/dev/null 2>&1; sleep 3; colors e62d42 5
say "C: the setting, with the right"
for c in $SEEDS; do echo "  $c: $(a secure --es color $c)"; colors $c 6; done
say "C: a new wallpaper of Guppy leaves it alone"
a look --es color 3584e4 --es picture beach; colors 3a944a 12
say "C: and back"
a clear; colors 3584e4
say crashes; sh_ "logcat -d -b crash -v brief" | grep -A6 wi_wissen | head -20
exit 0
