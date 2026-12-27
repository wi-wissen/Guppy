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
night state; look start; page 0-light
echo "== 1 UiModeManager.setNightMode"; night api; look after; sh_ "logcat -d -s UiModeManager:*" | tail -3
echo "== 2 the setting with WRITE_SECURE_SETTINGS"; sh_ pm grant $APP android.permission.WRITE_SECURE_SETTINGS; night secure; look "after writing"
sh_ input keyevent SLEEP; sleep 3; sh_ input keyevent WAKEUP; look "after the screen was off"
echo "== 2b leaving the car mode, which reads the setting again"; before=$(sh_ dumpsys activity activities | grep -c 'state=RESUMED'); shot 2b-before; night car; shot 2b-at-once; look "after car mode"; shot 2b-after; page 2b-dark
sh_ dumpsys notification --noredact | grep -iE 'NotificationRecord.*(android|car)' | head
night secure --ez on false; night car; look "and light again"
echo "== 2c the setting, and a restart"; night secure; timeout 30 adb reboot; sleep 20; booted; sleep 20; look "after the restart"; shot 2c-restart
night secure --ez on false; night car; look "light"
echo "== 3 what somebody notices while another app is open"
sh_ am start -a android.intent.action.VIEW -d "http://10.0.2.2:8099/dark.html" >/dev/null; sleep 8
for on in true false; do
    sh_ logcat -b all -c; night secure --ez on $on; night car; for n in 1 2 3; do shot 3-$on-$n; done; sleep 4
    sh_ dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'
    echo "  notifications, relaunches and car mode:"; sh_ "logcat -b events,main,system -d -v time" | grep -E 'notification_enqueue|wm_relaunch|am_relaunch|CAR_MODE|CarMode|UiModeManager|wm_create_activity' | cut -c1-220 | head -30 | sed 's/^/     /'
done
echo "== 4 a car mode of the user or another app stays"; sh_ cmd uimode car yes; night secure; night car; sh_ dumpsys uimode | grep -E 'mCarModeEnabled'; sh_ cmd uimode car no; look "end"
exit 0
