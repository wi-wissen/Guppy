#!/usr/bin/env bash
# Guppy on an emulator, as a real device owner, through the commands of docs/SETUP-PROTOCOL.md.
#
#   GUPPY_APK, GUPPY_APK_NEXT  debug builds with the same signature, the second with a higher version code
#   GUPPY_API                  API level of the emulator (default: asked from it)
#   GUPPY_OUT                  directory for screenshots and logs (default: e2e-out)
#   GUPPY_PART                 only one of the two parts that CI runs side by side, each on a tablet of its own:
#                              "rules" (what a pupil can and cannot do, resets, desktop mode, a new day, update) or "lessons"
#                              (real restarts, "Meine Dateien", the classroom, a monitor). Without it everything, one after the other.
#   GUPPY_ONLY=internet-block  after the setup only the long measurement of internet_block.py, GUPPY_ROUNDS rounds
#
# Needs a fresh emulator without accounts and with "adb root" (images "default" or "google_apis").
# Every check is counted; the script goes on after a failure and ends with 1 if there was one.
set -uo pipefail

APP=io.github.wi_wissen.goldfish
: "${GUPPY_APK:?}" "${GUPPY_APK_NEXT:?}"
case "${GUPPY_PART:-}" in "" | rules | lessons) ;; *) echo "GUPPY_PART is rules or lessons, not \"$GUPPY_PART\"" >&2; exit 2 ;; esac
OUT=${GUPPY_OUT:-e2e-out}
mkdir -p "$OUT"
KEYS=$(mktemp -d) # the school key of this run, thrown away afterwards
passed=0 failed=0 complete=

say() { printf '\n== %s\n' "$*"; }
ok() { passed=$((passed + 1)); printf 'ok    %s\n' "$1"; }
bad() { failed=$((failed + 1)); printf 'FAIL  %s\n' "$1"; [ -z "${2:-}" ] || printf '      %s\n' "$2"; }
# check <name> <command...>: the command decides
check() { local name=$1; shift; if "$@" >/dev/null 2>&1; then ok "$name"; else bad "$name" "$*"; explain; fi; }
# What was in front and what the app wrote, because nobody can look at the emulator afterwards.
explain() {
    sh_ dumpsys activity activities | grep -E -A2 'ResumedActivity|mLockTaskModeTasks' | grep -v rootWasReset | head -9 | sed 's/^ */      | /'
    sh_ "logcat -d -v time -s Guppy:* GuppyE2e:* AndroidRuntime:E ActivityTaskManager:I LockTaskController:* MediaProjectionManagerService:* MediaProjectionPermissionActivity:* ActivityManager:I" | grep -vE "ActivityManager.*(Start proc|Background|Slow|START|Flag|Displayed)" | grep -vE "beginning of" | grep -vE 'ProcessObserver|frozen apps|E2eReceiver|BIND_PLAY' | tail -60 | cut -c1-260 | sed 's/^/      > /'
    # Which page Android opened and closed, and why.
    sh_ "logcat -b events -d -v time | grep -E 'wm_(create|finish|destroy|new_intent|task_created|task_removed)' | grep -E '$APP|wm_task'" | tail -25 | cut -c1-220 | sed 's/^/      % /'
}
# has <name> <text> <regular expression>
has() { if grep -Eq -- "$3" <<<"$2"; then ok "$1"; else bad "$1" "no match for /$3/ in: $(head -c 600 <<<"$2")"; fi; }
hasnot() { if grep -Eq -- "$3" <<<"$2"; then bad "$1" "found /$3/ in: $(head -c 600 <<<"$2")"; else ok "$1"; fi; }

sh_() { timeout 60 adb shell "$@" 2>&1 | tr -d '\r'; }
shot() { timeout 30 adb exec-out screencap -p > "$OUT/$1.png" || true; }
# do_ <command> [am extras...]: asks the receiver of the debug build and prints its answer
do_() {
    local command=$1; shift
    sh_ am broadcast -n $APP/.E2eReceiver --es do "$command" "$@" | sed -n 's/^Broadcast completed: result=1, data="\(.*\)"$/\1/p'
}
state() { do_ state; }
# "dpm list-owners" exists from Android 12 on
owners() {
    if [ "$API" -ge 31 ]; then sh_ dpm list-owners
    elif sh_ dumpsys device_policy | grep -q 'Device Owner:'; then echo "an owner"
    else echo "no owners"; fi
}
field() { python3 -c 'import json,sys
try: print(json.loads(sys.argv[1]).get(sys.argv[2]))
except ValueError: print("?")' "$1" "$2"; }
top() { sh_ dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity:' | head -1; }
# until_ <seconds> <function>: waits until the function succeeds
until_() { local end=$((SECONDS + $1)); shift; while ! "$@"; do [ $SECONDS -lt $end ] || return 1; sleep 2; done; }

on_top() { top | grep -q "$1"; }
answers() { [ -n "$(state)" ]; }
reset_done() {
    local s; s=$(state)
    [ "$(field "$s" resetting)" = False ] && [ "$(field "$s" reset_boot)" = "$(field "$s" boot)" ]
}
booted() { [ "$(sh_ getprop sys.boot_completed)" = 1 ]; }
root() { timeout 30 adb root >/dev/null 2>&1; sleep 2; timeout 60 adb wait-for-device; }

# The app locks USB debugging after every start; the hook in the debug build opens it again.
usb_was_locked() {
    local s; s=$(state)
    [[ "$(field "$s" usb)" == "boot=$(field "$s" boot) "* ]]
}
wait_after_lock() {
    if ! until_ 90 usb_was_locked; then
        # The adb server sometimes keeps a dead connection.
        echo "note  $(adb devices | sed -n 2p); connecting again"
        adb kill-server; adb start-server >/dev/null 2>&1
        if ! until_ 90 usb_was_locked; then
            bad "$1: the emulator answers again" "$(adb devices | sed -n 2p); state: $(state)"
            tail -40 "$OUT/logcat-live.txt" | cut -c1-240 | sed 's/^/      > /'
            exit 1
        fi
    fi
    root
    has "$1: USB debugging was blocked" "$(field "$(state)" usb)" 'restriction=true adb_enabled=0'
}

finish_logs() {
    rm -rf "$KEYS"
    timeout 60 adb logcat -d > "$OUT/logcat-end.txt" 2>/dev/null
    timeout 60 adb shell dumpsys device_policy > "$OUT/device_policy.txt" 2>/dev/null
    printf '\n%d checks passed, %d failed (API %s)\n' "$passed" "$failed" "${API:-?}" | tee "$OUT/summary.txt"
    # Whatever ended the script: only a complete run without a failure is a success.
    [ -n "$complete" ] || echo "FAIL  the test did not get to its end"
    [ -n "$complete" ] && [ "$failed" -eq 0 ] || exit 1
}
trap finish_logs EXIT
# A process that died and came back must not stay unnoticed. Not every death leaves a line "FATAL", so the process is
# compared as well; Android knows why it ended.
pid() { sh_ pidof $APP; }
alive_since() { living=$(pid); }
no_crash() {
    hasnot "$1: the app has not crashed" "$(sh_ "logcat -d -b crash -v brief" | grep -A12 wi_wissen)" 'FATAL|Fatal signal|>>> '
    [ "$(pid)" = "$living" ] && { ok "$1: it is still the same process"; return; }
    bad "$1: it is still the same process" "$living, now $(pid)"
    sh_ dumpsys activity exit-info $APP | grep -vE '^ *$' | head -40 | cut -c1-500 | sed 's/^/      | /'
    sh_ 'newest=$(ls -t /data/anr/anr_* 2>/dev/null | head -1); [ -n "$newest" ] && cat "$newest"' | "$(dirname "$0")/frozen.py" "$APP" | cut -c1-220 | sed 's/^/      @ /'
    sh_ "logcat -d -b crash -v time" | tail -60 | cut -c1-240 | sed 's/^/      > /'
    sh_ 'newest=$(ls -t /data/tombstones/* 2>/dev/null | grep -v "\.pb" | head -1); [ -n "$newest" ] && head -70 "$newest"' | cut -c1-200 | sed 's/^/      # /'
    sh_ "logcat -d -v time" | grep -iE 'lowmemorykiller|lmkd|oom|has died|am_kill|libc *\(|DEBUG *\(' | tail -15 | cut -c1-240 | sed 's/^/      + /'
}

timeout 180 adb wait-for-device
until_ 180 booted
API=${GUPPY_API:-$(sh_ getprop ro.build.version.sdk)}
root

# An app every image has, to leave traces in and to use in the kiosk.
VICTIM=
for name in com.android.chrome org.chromium.webview_shell com.google.android.calendar com.android.calendar com.android.deskclock com.google.android.deskclock com.android.contacts com.google.android.contacts; do
    if sh_ pm path "$name" | grep -q '^package:' && sh_ cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$name" | grep -q "$name/"; then
        VICTIM=$name
        break
    fi
done
say "API $API, test app: ${VICTIM:-none}"
[ -n "$VICTIM" ] || { bad "a test app is installed"; exit 1; }

say "Checks and rights"
has "no accounts" "$(sh_ dumpsys account)" 'Accounts: 0'
has "one user" "$(sh_ pm list users | grep -c UserInfo)" '^1$'
has "no device owner" "$(owners)" 'no owners'
has "the APK installs" "$(timeout 180 adb install -r "$GUPPY_APK" 2>&1)" Success
status() { sh_ content read --uri "content://$APP.setup/status"; }
finish() { sh_ am broadcast -n "$APP/.setup.FinishReceiver"; }
has "status before the rights" "$(status)" '"device_owner":false'
answer=$(finish)
has "finish without rights is refused" "$answer" 'result=2'
has "and names the reasons" "$answer" 'not_device_owner.*missing_right.*missing_file'
# Android 16 speaks of accounts that do not exist until it has looked for them.
set_owner() { answer=$(sh_ dpm set-device-owner "$APP/.admin.AdminReceiver"); grep -q Success <<<"$answer"; }
if until_ 40 set_owner; then ok "device owner"; else bad "device owner" "$answer"; exit 1; fi
sh_ cmd appops set $APP PROJECT_MEDIA allow
sh_ cmd appops set $APP MANAGE_EXTERNAL_STORAGE allow
sh_ pm grant $APP android.permission.WRITE_SECURE_SETTINGS
sh_ cmd notification allow_listener $APP/.notices.NoticeListener
answer=$(status)
for right in device_owner project_media all_files secure_settings; do
    has "status: $right" "$answer" "\"$right\":true"
done

say "Configuration"
send() { timeout 60 adb shell "content write --uri content://$APP.setup/$1"; }
echo '{"version": 1, "room": "e2e room"}' | send device.json
echo '{"version": 1, "password": "e2e-password"}' | send admin.json
answer=$(status)
has "a wrong file is reported" "$answer" '"device.json":\{"ok":false'
hasnot "without its content" "$answer" 'e2e room"|e2e-password'
has "finish refuses it" "$(finish)" 'result=2.*invalid_file'
echo '{"version": 1, "room": "e2e", "number": "01"}' | send device.json
echo '{"version": 1, "wifi": {"ssid": "AndroidWifi", "password": ""}}' | send network.json
# Without "apps" the ten apps of the standard list would come from the internet in the middle of the test.
printf '{"version": 1, "apps": [], "kiosk": {"enabled": false, "packages": ["%s"]}}' "$VICTIM" | send android.json
ssh-keygen -q -t ed25519 -N '' -C goldfish-classroom -f "$KEYS/school"
python3 -c 'import json,sys; print(json.dumps({"version": 1, "private_key": open(sys.argv[1]).read()}))' "$KEYS/school" | send classroom.json
echo '{"version": 1, "services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://10.0.2.2:8765/", "personal": true}]}]}' | send netdrives.json
has "an unknown name is refused" "$(echo x | send other.json 2>&1)" 'Exception|rror'
answer=$(status)
for file in device admin network android classroom netdrives; do has "$file.json is accepted" "$answer" "\"$file.json\":\{\"ok\":true"; done
sh_ am start -n $APP/.HomeActivity >/dev/null; sleep 4; shot 01-setup

traces() {
    adb shell "echo secret > /sdcard/Download/e2e.txt; mkdir -p /sdcard/Pictures/e2e; echo x > /sdcard/Pictures/e2e/a.jpg; echo x > /sdcard/Documents/b.txt"
    # As many as a pupil may leave, so that deleting takes a moment.
    adb shell 'i=0; while [ $i -lt 400 ]; do d=/sdcard/DCIM/e2e$((i % 40)); [ -d $d ] || mkdir -p $d; echo x > $d/$i.jpg; i=$((i + 1)); done'
    adb shell "mkdir -p /data/data/$VICTIM/files; echo secret > /data/data/$VICTIM/files/e2e-marker"
    adb shell "settings put system screen_brightness 3"
    check "traces are there" adb shell "test -f /sdcard/Download/e2e.txt && test -f /data/data/$VICTIM/files/e2e-marker"
}
traces_gone() {
    has "$1: files are gone" "$(sh_ "find /sdcard/Download /sdcard/Pictures /sdcard/Documents /sdcard/DCIM -type f 2>/dev/null | grep -v /.thumbnails/")" '^$' 
    check "$1: app data are gone" adb shell "! test -e /data/data/$VICTIM/files/e2e-marker"
    hasnot "$1: brightness is back" "$(sh_ settings get system screen_brightness)" '^3$'
    local s; s=$(state)
    has "$1: every step worked" "$(field "$s" reset_failures)" '^\[\]$'
    [ "$(field "$s" reset_failures)" = "[]" ] || explain
}

# A new session begins with the sign-in of "Meine Dateien".
to_start_screen() {
    check "the sign-in is offered" until_ 30 on_top FilesActivity
    # Somebody is there; without a touch it would open again shortly after the start. A page that is not drawn yet gets
    # no touch, which takes a while on a slow emulator.
    check "a touch counts" until_ 20 touched
    sleep 1
    sh_ input keyevent HOME
    check "start screen in front" until_ 30 on_top HomeActivity
    # Android's own lock screen may come late; it would stand between the pupil and the tablet.
    check "no lock screen of Android" no_keyguard
}
touched() { sh_ input tap 20 400; sleep 1; [ "$(field "$(state)" new_session)" = False ]; }
no_keyguard() {
    local said; said=$(sh_ "dumpsys window; dumpsys activity activities" | grep -oE '(is|m)KeyguardShowing=[a-z]+' | sort -u)
    [ -n "$said" ] && ! grep -q '=true' <<<"$said"
}

say "Finish"
traces
# Shows the last moments even if the connection does not come back.
adb logcat -v time 'Guppy:*' 'GuppyE2e:*' 'AndroidRuntime:E' 'AdbService:*' 'AdbDebuggingManager:*' 'UsbDeviceManager:*' '*:F' > "$OUT/logcat-live.txt" 2>&1 &
do_ keep_usb >/dev/null
answer=$(finish)
has "finish is accepted" "$answer" 'result=1, data="\{"ok":true\}"'
sleep 1; shot 02-cover
gone() { ! timeout 5 adb get-state >/dev/null 2>&1; }
if until_ 6 gone; then echo "note  adb is gone, as wanted"; else echo "note  adb still answers (some images keep it)"; fi
wait_after_lock "finish"
until_ 180 reset_done
traces_gone "finish"
s=$(state)
echo "      $s"
# The emulator knew this network before, as a tablet does that was connected in Android's assistant.
wifi_is_there() { sh_ cmd wifi list-networks | grep -q AndroidWifi; }
check "the Wi-Fi of the school is stored" until_ 20 wifi_is_there
wifi_is_connected() { sh_ cmd wifi status | grep -q 'is connected to.*AndroidWifi'; }
check "and the tablet is connected to it" until_ 60 wifi_is_connected
has "every rule was accepted" "$(field "$s" policy_failures)" '^\[\]$'
has "no calls and text messages from a pupil's device" "$(sh_ dumpsys user)" "no_outgoing_calls"
[ "$API" -lt 33 ] || has "no Wi-Fi Direct from a pupil's device" "$(sh_ dumpsys user)" "no_wifi_direct"
has "only the opened USB rule is missing" "$(field "$s" missing_rules)" "^\['no_debugging_features'\]$"
hasnot "the status is closed" "$(status)" '"protocol"'
has "the finish is closed" "$(finish)" 'result=0'
to_start_screen
sleep 3; shot 03-start

if [ "${GUPPY_ONLY:-}" = internet-block ]; then
    say "How tight is the internet block?"
    if timeout 2400 python3 "$(dirname "$0")/internet_block.py" "$KEYS/school" e2e-01 "${GUPPY_ROUNDS:-50}"; then ok "all of it"; else bad "all of it"; explain; fi
    complete=yes
    exit
fi

part() { [ "${GUPPY_PART:-$1}" = "$1" ]; }
accessible() { [ "$(field "$(state)" accessibility)" = True ]; }
kiosk_on() { [ "$(field "$(state)" lock_task)" = 1 ]; }
kiosk_off() { [ "$(field "$(state)" lock_task)" = 0 ]; }

# no_shade <check>: whether notifications or quick settings open, by a swipe or by any other way
shade_open() { sh_ dumpsys window | grep mCurrentFocus | grep -q NotificationShade; }
no_shade() {
    local open=
    sh_ input swipe 1900 3 1900 1300 250; sleep 1; shade_open && open=swipe
    sh_ cmd statusbar expand-notifications; sleep 1; shade_open && open="$open notifications"
    sh_ cmd statusbar expand-settings; sleep 1; shade_open && open="$open settings"
    sh_ cmd statusbar collapse; sleep 1
    if [ -z "$open" ]; then ok "$1"; else bad "$1" "opened by: $open"; fi
}

# with_python <script> [arguments...]: runs a script that prints the same lines, and counts them
with_python() {
    local answer wrong late=0
    answer=$(timeout 900 python3 "$(dirname "$0")/$1" "${@:2}" 2>&1) || { [ $? -ne 124 ] || late=1; }
    printf '%s\n' "$answer"
    passed=$((passed + $(grep -c '^ok ' <<<"$answer")))
    wrong=$(grep -c '^FAIL ' <<<"$answer")
    if grep -q '^Traceback' <<<"$answer"; then wrong=$((wrong + 1)); fi
    if [ "$late" -eq 1 ]; then echo "FAIL $1 did not end within 15 minutes"; wrong=$((wrong + 1)); fi
    failed=$((failed + wrong))
    [ "$wrong" -eq 0 ] || explain
}

if part rules; then

say "Protection"
has "no other installations" "$(timeout 60 adb install -r "$GUPPY_APK" 2>&1)" 'restrict|RESTRICT|Failure|failed'
has "no new users" "$(sh_ pm create-user e2e)" 'rror|restrict'
has "not removable" "$(sh_ pm uninstall "$APP")" 'Failure|rror'
# "am force-stop" refuses a device owner, so this is a crash. Nobody asks the app anything: it must come by itself.
crash() { before=$(pid); sh_ "kill -9 $before"; }
again() { local now; now=$(pid); [ -n "$now" ] && [ "$now" != "$before" ] && on_top HomeActivity; }
for _ in 1 2 3; do crash; check "comes back after a crash" until_ 60 again; done

say "Android's settings are not for pupils"
# tap_desc <beginning of a description>: touches the middle of that element
tap_desc() {
    local at; at=$(sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '<node [^>]*>' | grep -m1 -E "content-desc=\"($1)" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9\n' ' ')
    # shellcheck disable=SC2086 # four numbers
    [ -n "$at" ] && { set -- $at; sh_ input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); }
}
# Where Android lets the app be suspended, it shows its own notice instead.
no_settings() { ! top | grep "settings" | grep -qv ActionDisabledByAdminDialog; }
# On top of the start screen may be the sign-in of Guppy.
led_back() { on_top HomeActivity || on_top FilesActivity || top | grep -q ActionDisabledByAdminDialog; }
for page in SETTINGS WIFI_SETTINGS ACCESSIBILITY_SETTINGS DATE_SETTINGS APPLICATION_SETTINGS SECURITY_SETTINGS; do
    sh_ am start -a android.settings.$page >/dev/null 2>&1; sleep 1
    check "$page leads nowhere" until_ 10 led_back
    sleep 2; check "and stays closed" no_settings
    sh_ input keyevent HOME; sleep 1
done
# These pages belong to the app for permissions.
no_page() { ! top | grep -q permissioncontroller; }
for action in android.intent.action.SAFETY_CENTER android.intent.action.MANAGE_PERMISSIONS android.settings.MANAGE_DEFAULT_APPS_SETTINGS android.settings.HOME_SETTINGS android.intent.action.REVIEW_PERMISSION_USAGE android.intent.action.MANAGE_UNUSED_APPS; do
    answer=$(sh_ am start -W -a $action)
    if grep -qE 'unable to resolve|Error' <<<"$answer"; then echo "note  ${action##*.}: not on this version"; continue; fi
    sleep 2; check "${action##*.} leads nowhere" until_ 10 no_page
    sleep 2; check "and stays closed" no_page
    sh_ input keyevent HOME; sleep 1
done
# And these to other parts of Android.
no_other() { ! top | grep -qE 'android\.gms|storagemanager'; }
for action in com.google.android.gms.autofill.ACTION_SETTINGS com.android.settings.action.EXTRA_SETTINGS android.os.storage.action.MANAGE_STORAGE; do
    answer=$(sh_ am start -W -a $action)
    if grep -qE 'unable to resolve|Error' <<<"$answer"; then echo "note  ${action##*.}: not on this version"; continue; fi
    sleep 2; check "${action##*.} of ${action%.*} leads nowhere" until_ 10 no_other
    sleep 2; check "and stays closed" no_other
    sh_ input keyevent HOME; sleep 1
done
# Nobody is thrown out of an app, neither from its pages nor by the notice that something is blocked.
led() { sh_ "logcat -d -s Guppy:I | grep -c 'led away'"; }
before=$(led); sh_ monkey -p com.android.chrome -c android.intent.category.LAUNCHER 1 >/dev/null
check "Chrome opens" until_ 20 on_top com.android.chrome
sleep 6; check "and stays" on_top com.android.chrome
sh_ am start -a android.settings.SHOW_ADMIN_SUPPORT_DETAILS >/dev/null
check "a notice of the admin opens" until_ 10 on_top ActionDisabledByAdminDialog
sleep 4; check "and stays" on_top ActionDisabledByAdminDialog
sh_ input keyevent BACK; check "Chrome comes back" until_ 10 on_top com.android.chrome
has "nobody was led away" "$(($(led) - before))" '^0$'
sh_ input keyevent HOME; sleep 1
# The app for permissions also asks a pupil, and that must go on.
sh_ am start -n $APP/.E2eFieldActivity --ez ask true >/dev/null
question() { top | grep -q GrantPermissionsActivity; }
check "an app may ask for the camera" until_ 15 question
sleep 4; check "the question stays" question
allow() { sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '<node [^>]*permission_allow[^>]*>' | grep -m1 'clickable="true"' | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9\n' ' ' | { read -r l t r b && adb shell input tap $(((l + r) / 2)) $(((t + b) / 2)) </dev/null; }; }
check "a pupil can answer it" allow
# The tablet itself searches the long list: "grep -q" would end before it is complete, and that counts as a failure.
camera() { sh_ "dumpsys package $APP | grep 'android.permission.CAMERA: granted'"; }
granted() { [[ $(camera) == *granted=true* ]]; }
until_ 10 granted; has "and the answer counts" "$(camera)" 'granted=true'
sh_ input keyevent HOME; sleep 1
no_shade "the quick settings stay closed on the start screen"
sh_ monkey -p "$VICTIM" -c android.intent.category.LAUNCHER 1 >/dev/null; until_ 20 on_top "$VICTIM"
no_shade "and in an app"
sh_ input keyevent HOME; sleep 1

say "One page of the settings for the choice of a projector"
note() { sh_ "logcat -d -s Guppy:I GuppyE2e:I | tail -5" | sed 's/^/      > /'; }
echo "      this tablet: $(sh_ cmd package resolve-activity --brief -a android.settings.CAST_SETTINGS | tail -1), Guppy: $(do_ projector)"
sleep 3; echo "      in front: $(top)"; shot projector-page; sh_ input keyevent HOME; sleep 4
# An emulator has no projector and need not have the page, so the one for the display stands in for it.
one_page() { do_ one_page --es text android.settings.DISPLAY_SETTINGS; }
page_open() { top | grep -qE 'DisplaySettings|SettingsHomepage'; }
opened=$(one_page); has "the one page is allowed" "$opened" 'true$'
check "and opens" until_ 10 page_open; shot projector-one
sleep 5; check "and stays" page_open || note
for page in WIFI_SETTINGS SETTINGS; do
    [ "$page" = WIFI_SETTINGS ] || { one_page >/dev/null; until_ 10 page_open; sleep 4; }
    sh_ am start -a android.settings.$page >/dev/null 2>&1
    check "$page beside it leads back" until_ 10 led_back
    sleep 2; check "and stays closed" no_settings
    sh_ input keyevent HOME; sleep 1
    sh_ am start -a android.settings.DISPLAY_SETTINGS >/dev/null 2>&1; sleep 1
    check "and the page is closed with it" until_ 10 led_back
    sleep 2; check "and stays closed" no_settings
    sh_ input keyevent HOME; sleep 1
done
for way in HOME "another app"; do
    one_page >/dev/null; until_ 10 page_open; sleep 4
    if [ "$way" = HOME ]; then sh_ input keyevent HOME; else sh_ monkey -p "$VICTIM" -c android.intent.category.LAUNCHER 1 >/dev/null; until_ 20 on_top "$VICTIM"; fi
    sleep 2; sh_ am start -a android.settings.DISPLAY_SETTINGS >/dev/null 2>&1; sleep 2
    check "closed after: $way" until_ 10 no_settings
    sh_ input keyevent HOME; sleep 1
done
# On the start screen Guppy's own come instead, also from the very edge, where Android's status bar lies.
words() { sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml"; }
# Seen by its window: uiautomator would end Guppy's service, and the sheet with it.
own_panel() { [ "$(sh_ "dumpsys window windows | grep -cE 'Window #[0-9]+ .*Guppy sheet'")" -gt 0 ] 2>/dev/null; }
# As slow as a finger. The tool waits for the app after every step, so a short swipe on a slow emulator has only few.
swipe_up() { sh_ input swipe 1280 1000 1280 200 900; }
all_apps() { words | grep -q 'Search apps'; }
no_panel() { ! own_panel; }
no_all_apps() { ! all_apps; }
do_ desktop --ez on false >/dev/null; sleep 2; shot 03-home
sh_ input swipe 1900 3 1900 900 300
check "a swipe from the edge opens Guppy's quick settings" until_ 10 own_panel
shot 03-quick; sh_ input keyevent HOME; check "home closes them" until_ 10 no_panel
sh_ input tap 1900 10; check "a touch on the status bar opens them too" until_ 10 own_panel
sh_ input keyevent BACK; check "back closes them" until_ 10 no_panel
sh_ input swipe 400 3 400 900 300; check "the left half opens the notifications" until_ 10 own_panel
shot 03-notices; sh_ input tap 1900 1400; check "a touch beside them closes them" until_ 10 no_panel
swipe_up; check "a swipe up shows all apps" until_ 10 all_apps
shot 03-all-apps; sh_ input keyevent HOME; check "home closes them" until_ 10 no_all_apps
no_keyboard() { [ -z "$(sh_ "dumpsys input_method | grep -m1 mInputShown=true")" ]; }
check "and the keyboard goes with them" until_ 10 no_keyboard
# The finger may turn back half way.
finger() { sh_ input motionevent "$@"; }
finger DOWN 1280 1300; for y in 1200 1100 1000 900 800; do finger MOVE 1280 $y; done; shot 03-motion-1-half-way
for y in 900 1000 1100 1200 1290; do finger MOVE 1280 $y; done; finger UP 1280 1290
check "turned back, they stay closed" until_ 10 no_all_apps
# The way of the gesture "back" shows where it leads (Android 13 and later).
if [ "$API" -ge 33 ]; then
    swipe_up; until_ 10 all_apps
    # In one stroke: Android takes a finger that rests at the edge for a quarter of a second for something else.
    back_swipe() { sh_ input swipe 2 800 1000 800 "$1"; }
    no_keyboard || { echo "note  the first way back closes the keyboard"; back_swipe 1000; until_ 10 no_keyboard; }
    back_swipe 5000 & sleep 2; shot 03-motion-2-back; wait $!
    check "the gesture back closes them" until_ 10 no_all_apps
    sh_ input keyevent HOME
fi
# What the apps offer themselves is given to the home app only.
offered=$(do_ shortcuts); has "Android gives the shortcuts of the apps" "$offered" '^[a-z][a-zA-Z0-9_.]+=.'
# middle_of <text>: of that element
middle_of() { words | grep -oE '<node [^>]*>' | grep -m1 -F "text=\"$1\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9\n' ' ' | awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }'; }
press_shortcuts() {
    local app label first at
    while IFS='=' read -r app first; do
        label=$(do_ label --es package "$app"); at=$(middle_of "$label"); [ -n "$at" ] || continue
        # shellcheck disable=SC2086 # two numbers
        set -- $at; sh_ input swipe "$1" "$2" "$1" "$2" 1200; sleep 1; shot 03-shortcuts
        words | grep -qF "text=\"$first\"" && return 0
        sh_ input keyevent BACK
    done < <(tr ';' '\n' <<<"$offered")
    return 1
}
echo "note  offered: $(head -c 400 <<<"$offered")"
check "a long press on an app shows them" press_shortcuts
sh_ input keyevent HOME; sleep 1
sh_ input swipe 1500 600 1500 600 1200; sleep 1; shot 03-style
at=$(middle_of 'Wallpaper &amp; style'); has "a long press on the empty screen offers the background" "$at" '[0-9]'
# shellcheck disable=SC2086 # two numbers
[ -z "$at" ] || sh_ input tap $at; check "and leads there" until_ 10 on_top SettingsActivity
sh_ input keyevent HOME; sleep 1
# Pictures of an app growing out of its icon and closing, slowed down.
speed() { for it in window_animation_scale transition_animation_scale animator_duration_scale; do sh_ settings put global $it "$1"; done; }
speeds=$(sh_ settings get global transition_animation_scale); speed 10
at=$(middle_of Settings)
# shellcheck disable=SC2086 # two numbers
if [ -n "$at" ]; then
    sh_ input tap $at; for n in 1 2 3 4 5; do shot 03-motion-3-open-$n; done; sleep 5
    sh_ input keyevent HOME; for n in 1 2 3; do shot 03-motion-4-close-$n; done; sleep 5
fi
speed "${speeds:-0}"; sh_ input keyevent HOME; sleep 1
# The strip that catches these touches lies over every app, as long as Android's bar is visible.
strip() { [ "$(sh_ dumpsys window windows | grep -cE 'Window #[0-9]+ .*Guppy top')" = "$1" ]; }
check "one strip lies over the start screen" until_ 10 strip 1
sh_ monkey -p "$VICTIM" -c android.intent.category.LAUNCHER 1 >/dev/null; until_ 20 on_top "$VICTIM"; sleep 2
check "and over another app" until_ 10 strip 1
sh_ logcat -b events -c
sh_ input swipe 1900 3 1900 900 300; check "there Guppy's quick settings come too" until_ 10 own_panel
shot 03-panel-over-app; sh_ input keyevent BACK; check "back closes them, not the app" until_ 10 no_panel
check "the app is still in front" on_top "$VICTIM"
hasnot "and was not paused meanwhile" "$(sh_ logcat -b events -d | grep -E 'wm_on_paused_called' | grep -v goldfish)" 'paused'
sh_ input swipe 1900 3 1900 900 300; until_ 10 own_panel; sh_ input keyevent HOME; check "home closes both" until_ 10 no_panel
check "and leads to the start screen" until_ 10 on_top HomeActivity
sh_ am start -a android.media.action.STILL_IMAGE_CAMERA >/dev/null; sleep 6
check "none over an app in full screen" until_ 10 strip 0
sh_ input keyevent HOME; check "it is back" until_ 10 strip 1
sh_ input keyevent --longpress POWER; sleep 2
check "none under Android's power menu" until_ 5 strip 0
sh_ input keyevent BACK; sleep 1; sh_ input keyevent HOME
# On some images it is Google's assistant. After the lock page Guppy would lead back to it.
check "it is back when that has gone" until_ 20 strip 1
do_ lock >/dev/null; until_ 20 on_top HomeActivity; check "none over the lock page" until_ 10 strip 0
do_ unlock >/dev/null; check "it is back after the lock page" until_ 15 strip 1
do_ kiosk --es package "$VICTIM" --ei minutes 5 >/dev/null; until_ 20 on_top "$VICTIM"; check "also with only certain apps" until_ 15 strip 1
sh_ input swipe 1900 3 1900 900 300; check "and the quick settings" until_ 10 own_panel; shot 03-panel-kiosk; sh_ input keyevent BACK
do_ kiosk_end >/dev/null; check "and after that" until_ 15 strip 1
crash; check "the start screen comes back after a crash" until_ 60 again
do_ desktop --ez on false >/dev/null; check "and one strip with it" until_ 15 strip 1
do_ admin >/dev/null
check "none where Android's bar is open" until_ 15 strip 0
sh_ input keyevent HOME; check "it is back when the admin is done" until_ 15 strip 1
do_ desktop --ez on true >/dev/null; sleep 1; check "none in the desktop mode" until_ 10 strip 0
sh_ am start -n $APP/.SettingsActivity >/dev/null; sleep 3; shot 03-controls
before=$(sh_ settings get system screen_brightness)
check "a pupil may change the brightness" tap_desc 'Helligkeit|Brightness'
sleep 1; hasnot "and it changes" "$(sh_ settings get system screen_brightness)" "^$before\$"
sh_ input keyevent HOME; sleep 1
sh_ settings put system screen_brightness_mode 0
# Nobody but an admin can switch the Wi-Fi of a pupil tablet, so the app switches it on again.
wifi_is() { [ "$(sh_ settings get global wifi_on)" = "$1" ]; }
do_ admin >/dev/null; sh_ svc wifi disable; check "the Wi-Fi is off" until_ 15 wifi_is 0
sh_ am start -a android.settings.SETTINGS >/dev/null; sleep 2; sh_ input keyevent HOME; sleep 2
sh_ input keyevent SLEEP; sleep 2; sh_ input keyevent WAKEUP
check "and comes back when the screen goes on" until_ 20 wifi_is 1
sleep 5; until_ 60 answers
gaps=$(do_ gaps); if [ "$gaps" = "[]" ]; then ok "the admin sees no gap in this"; else bad "the admin sees no gap in this" "$gaps"; fi
no_shade "the quick settings are closed again afterwards"
for scale in 0.85 1.15 1.3 1.5 1.8 2.0; do has "font size $scale" "$(do_ aids --es scale $scale --ez magnify true)" "^true $scale true$"; sleep 1; done
# The change reaches the pages a moment later. Without the pause above, Android has once stayed at the size before.
scales() { sh_ "dumpsys activity activities | grep -oE '[{ ][0-9.]+ [0-9?]+mcc' | sort | uniq -c"; }
large() { [[ $(scales) == *2.0* ]]; }
until_ 15 large; has "Android uses it" "$(scales)" '2\.0'
sh_ locksettings set-pin 2468 >/dev/null
no_lock() { [ "$(field "$(state)" screen_lock)" = False ]; }
check "a PIN does not last" until_ 20 no_lock
do_ admin >/dev/null
sh_ am start -a android.settings.SETTINGS >/dev/null; sleep 3
has "an admin gets in" "$(top)" 'SettingsHomepage'
sh_ input keyevent HOME; sleep 3
sh_ am start -a android.settings.SETTINGS >/dev/null; sleep 1
check "afterwards they are closed again" until_ 10 led_back
sh_ input keyevent HOME; sleep 1

say "The start screen of the school"
# Another app than the one in the folder, that the start screen offers too.
other=$(tr ';' '\n' <<<"$offered" | cut -d= -f1 | grep -vxF "$VICTIM" | head -1)
# The tablet itself searches the long list, see "camera".
paused() { [ -n "$(sh_ "dumpsys package $1 | grep -m1 'suspended=true'")" ]; }
runs() { ! paused "$1"; }
# New settings lock USB debugging for a moment; what is asked meanwhile gets lost.
settled() { sleep 5; until_ 60 answers; }
do_ home --es package "$VICTIM" >/dev/null; settled
[ -z "$other" ] || check "what is not on it pauses ($other)" until_ 20 paused "$other"
check "what is on it does not" runs "$VICTIM"
do_ desktop --ez on false >/dev/null; sh_ input keyevent HOME
folder() { words | grep -q 'Folder E2E'; }
check "it has a folder" until_ 15 folder; shot 03-school
swipe_up; sleep 2; check "and no way to all apps" no_all_apps
at=$(middle_of E2E); label=$(do_ label --es package "$VICTIM")
# shellcheck disable=SC2086 # two numbers
[ -z "$at" ] || sh_ input tap $at
inside() { [ -n "$(middle_of "$label")" ]; }
check "the folder opens" until_ 10 inside; shot 03-folder
at=$(middle_of "$label")
# shellcheck disable=SC2086 # two numbers
[ -z "$at" ] || sh_ input tap $at
check "and the app in it" until_ 20 on_top "$VICTIM"
sh_ input keyevent HOME; sleep 1; check "home leads back, the folder is closed" until_ 10 folder
do_ home >/dev/null; settled
[ -z "$other" ] || check "without a layout every app opens again" until_ 20 runs "$other"
do_ desktop --ez on true >/dev/null; sleep 1

say "Lock page"
do_ lock >/dev/null
locked() { [ "$(field "$(state)" locked_page)" = True ] && on_top HomeActivity; }
check "lock page in front" until_ 20 locked
sleep 2; shot 04-lock
hasnot "no notice of Android lies over it" "$(sh_ dumpsys window windows)" 'ImmersiveModeConfirmation'
has "Android takes the notice as read" "$(sh_ settings get secure immersive_mode_confirmations)" '^confirmed$'
sh_ input keyevent HOME; sh_ input keyevent BACK; sh_ input keyevent APP_SWITCH
sh_ am start -a android.settings.SETTINGS >/dev/null
sleep 3
check "still in front after home, back, overview and settings" locked
has "lock task mode" "$(field "$(state)" lock_task)" '^1$'
bars=$(sh_ cmd overlay list | grep -oE '\[x\] com.android.internal.systemui.navbar.[a-z]+' | cut -d' ' -f2 | head -1)
for bar in threebutton gestural; do
    sh_ cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.$bar 2>/dev/null; sleep 4
    for _ in 1 2 3; do
        sh_ "input keyevent APP_SWITCH; input keyevent HOME; input keyevent BACK; input swipe 1280 1598 1280 700 900; input keyevent APP_SWITCH"
        sleep 1; check "nobody gets past it ($bar)" until_ 8 locked
    done
    sleep 3; check "and it stays ($bar)" locked
done
[ -z "$bars" ] || sh_ cmd overlay enable-exclusive --category "$bars"
sleep 3; do_ unlock >/dev/null
unlocked() { [ "$(field "$(state)" locked_page)" = False ] && [ "$(field "$(state)" lock_task)" = 0 ]; }
check "lifted" until_ 20 unlocked
has "lock task mode ended" "$(field "$(state)" lock_task)" '^0$'
sleep 1; no_shade "the quick settings are closed after the lock page"

say "Lock while an app is open"
sh_ monkey -p "$VICTIM" -c android.intent.category.LAUNCHER 1 >/dev/null
until_ 20 on_top "$VICTIM"; sleep 2
do_ lock >/dev/null
check "lock page in front of the app" until_ 20 locked
sleep 2; do_ unlock >/dev/null
check "the app comes back" until_ 20 on_top "$VICTIM"
sh_ input keyevent HOME
# Right after an app has opened, Android does not say yet that it is in front.
for _ in 1 2 3; do
    sleep 2; sh_ monkey -p "$VICTIM" -c android.intent.category.LAUNCHER 1 >/dev/null
    until_ 20 on_top "$VICTIM"; do_ lock >/dev/null
    until_ 20 locked; sleep 2; do_ unlock >/dev/null
    check "also one that has just opened" until_ 20 on_top "$VICTIM"
    sh_ input keyevent HOME
done

say "Lock while a page of this app is open"
# Where lock task mode began decides who can end it, so several times.
for _ in 1 2 3; do
    sh_ am start -n $APP/.FilesActivity >/dev/null
    until_ 20 on_top FilesActivity
    do_ lock >/dev/null
    check "lock page in front of \"Meine Dateien\"" until_ 20 locked
    do_ unlock >/dev/null
    check "lifted" until_ 20 unlocked
done
sleep 2
check "start screen in front" on_top HomeActivity

say "The page that holds somebody gets lost"
# Android ends its lock task mode only for the page that began it. Another start screen that tries is closed itself.
home_starts() { sh_ "logcat -d -s ActivityTaskManager:I | grep 'START u0' | grep -c 'category.HOME'"; }
do_ lock >/dev/null; check "lock page in front" until_ 20 locked
sleep 2; sh_ am start -n $APP/.FilesActivity >/dev/null; sleep 2
echo "note  start screens closed: $(do_ lose_home)"; sleep 3
sh_ "dumpsys activity activities | grep -A3 mLockTaskModeTasks; dumpsys activity activities | grep -E 'Hist|Task\{'" | cut -c1-160 | head -20
starts=$(home_starts); do_ unlock >/dev/null
check "lifted" until_ 20 unlocked
sh_ input keyevent HOME; check "start screen in front" until_ 20 on_top HomeActivity
sleep 6; starts=$(($(home_starts) - starts)); echo "note  $starts starts of the start screen"
check "it opens a few times and not in a circle" test "$starts" -le 6
check "and stays" on_top HomeActivity

say "Kiosk"
do_ kiosk --es package "$VICTIM" --ei minutes 5 >/dev/null
check "kiosk is on" until_ 20 kiosk_on
check "its only app opens by itself" until_ 20 on_top "$VICTIM"
do_ kiosk --es package "$VICTIM" --ei minutes 4 >/dev/null; sleep 5
check "sent again, it leaves the pupil in the app" on_top "$VICTIM"
# A crash leads home and not into a loop.
sh_ am crash --user 0 "$VICTIM" >/dev/null 2>&1; sh_ "kill -9 \$(pidof $VICTIM)" 2>/dev/null
check "a crash of the app leads to the start screen" until_ 20 on_top HomeActivity
sleep 6; check "where the pupil stays" on_top HomeActivity
do_ kiosk --es package "$VICTIM" --ei minutes 5 >/dev/null; sleep 5
check "also when it is sent again" on_top HomeActivity
crash; check "and when Guppy itself has crashed" until_ 60 again
sleep 6; check "nothing opens" on_top HomeActivity
check "the kiosk is still on" until_ 20 kiosk_on
shot 05-kiosk
sh_ am start -a android.settings.SETTINGS >/dev/null; sleep 2
hasnot "another app stays closed" "$(top)" 'settings'
sh_ monkey -p "$VICTIM" -c android.intent.category.LAUNCHER 1 >/dev/null
check "the listed app opens" until_ 20 on_top "$VICTIM"
sh_ input keyevent HOME
check "home leads to the start screen" until_ 20 on_top HomeActivity
do_ kiosk_end >/dev/null; until_ 20 kiosk_off
# It may also begin while another app is in front, which Android then closes.
sh_ am start -a android.media.action.STILL_IMAGE_CAMERA >/dev/null; sleep 6
do_ kiosk --es package "$VICTIM" --ei minutes 5 >/dev/null
check "its only app opens, also over another app" until_ 25 on_top "$VICTIM"
do_ kiosk_end >/dev/null
check "kiosk ended" until_ 20 kiosk_off
sleep 2; no_shade "the quick settings are closed after the kiosk"

say "Reset on demand"
traces
before=$(field "$(state)" reset_time)
do_ reset >/dev/null; sleep 1
reset_again() { [ "$(field "$(state)" reset_time)" != "$before" ] && reset_done; }
check "ran" until_ 180 reset_again
traces_gone "on demand"
has "the font size is back" "$(sh_ settings get system font_scale)" '^1(\.0)?$'
has "and the magnification off" "$(sh_ settings get secure accessibility_display_magnification_enabled)" '^0$'
to_start_screen
for _ in 1 2 3; do crash; check "comes back after a crash that follows a reset" until_ 60 again; done

say "Reset while the class is locked"
do_ lock >/dev/null
check "lock page in front" until_ 20 locked
before=$(field "$(state)" reset_time)
do_ reset >/dev/null; sleep 1
check "ran" until_ 180 reset_again
check "still locked" until_ 20 locked
do_ unlock >/dev/null
check "lifted" until_ 20 unlocked
to_start_screen

say "The app dies in every reset"
do_ crashed_resets >/dev/null
crash
until_ 60 again
alive_since
stuck() { local s; s=$(state); [ "$(field "$s" stuck)" = True ] && [ "$(field "$s" lock_task)" = 1 ] && on_top HomeActivity; }
check "the tablet stays closed" until_ 60 stuck
sleep 2; shot 05-stuck
sh_ input keyevent HOME; sh_ input keyevent BACK
sh_ am start -a android.settings.SETTINGS >/dev/null; sleep 3
check "still closed after home, back and settings" stuck
do_ repair >/dev/null
free_for_admin() { on_top AdminActivity && [ "$(field "$(state)" lock_task)" = 0 ]; }
check "opens for an admin" until_ 30 free_for_admin
sh_ am start -a android.settings.SETTINGS >/dev/null
check "who can open Android's settings" until_ 20 on_top settings
sh_ input keyevent HOME
check "and is closed again afterwards" until_ 20 stuck
do_ reset >/dev/null
check "a reset that works opens it" until_ 180 kiosk_off
check "and is complete" until_ 60 reset_done
to_start_screen

no_crash "before the restart"

fi
if part lessons; then

say "Restart into a kiosk, while an app is opened again and again"
do_ kiosk_always --es package "$VICTIM" >/dev/null
check "the kiosk is on" until_ 20 kiosk_on
sleep 2
timeout 60 adb reboot
sleep 15
timeout 300 adb wait-for-device
while sleep 1; do timeout 5 adb shell am start -a android.media.action.STILL_IMAGE_CAMERA; done >/dev/null 2>&1 &
pushy=$!
until_ 240 booted
until_ 120 answers
wait_after_lock "restart into a kiosk"
check "the reset ran" until_ 240 reset_done
check "the kiosk begins all the same" until_ 20 kiosk_on
sleep 5
check "and stays" kiosk_on
hasnot "without the other app" "$(top)" 'amera'
check "its only app opens by itself after a restart" until_ 20 on_top "$VICTIM"
kill $pushy; wait $pushy 2>/dev/null
do_ kiosk_always >/dev/null
check "the kiosk ends" until_ 20 kiosk_off

say "Restart"
traces
sleep 2
timeout 60 adb reboot
sleep 15
timeout 300 adb wait-for-device
until_ 240 booted
until_ 120 answers
wait_after_lock "restart"
check "the reset ran" until_ 240 reset_done
traces_gone "restart"
s=$(state)
echo "      $s"
has "still device owner" "$(field "$s" owner)" True
has "configuration still there" "$(field "$s" name)" '^e2e-01$'
check "accessibility service is connected without a touch" until_ 60 accessible
alive_since
to_start_screen
sleep 2; shot 06-after-restart
no_shade "the quick settings are closed after the restart"
taken=$(do_ capture)
has "a picture of the screen without a question" "$taken" '^true$'
[ "$taken" = true ] || { shot 06-capture; explain; sh_ dumpsys media_projection | head -30; }
sleep 2
check "start screen in front again" until_ 20 on_top HomeActivity

say "Meine Dateien"
no_crash "before the files"
with_python files.py # kills the app on purpose
alive_since

say "Classroom, after the restart"
adb forward tcp:47100 tcp:47100 >/dev/null
with_python classroom.py "$KEYS/school" e2e-01 "$VICTIM"
shot 07-after-classroom
until_ 60 reset_done

say "A monitor"
with_python classroom.py "$KEYS/school" e2e-01 "$VICTIM" monitor
shot 08-after-monitor
until_ 60 reset_done

no_crash "after the restart"

fi
if part rules; then

alive_since
adb forward tcp:47100 tcp:47100 >/dev/null

say "Desktop mode, and a monitor that repeats the tablet"
with_python desktop.py "$KEYS/school" e2e-01 "$VICTIM"
until_ 60 reset_done

say "A new day"
with_python new_day.py "$VICTIM"
until_ 60 reset_done

no_crash "after the desktop mode and the new day"

say "The app dies while the internet is blocked"
with_python classroom.py "$KEYS/school" e2e-01 "$VICTIM" crash
until_ 60 answers

say "Update without data loss"
timeout 60 adb push "$GUPPY_APK_NEXT" /sdcard/Download/next.apk >/dev/null 2>&1
do_ install --es file /sdcard/Download/next.apk >/dev/null
updated() { [ "$(field "$(state)" version)" = 2 ]; }
check "the app updated itself without a question" until_ 120 updated
opened() { [ "$(field "$(state)" usb_opened)" -ge 1 ] 2>/dev/null; }
until_ 60 opened # the new version locks USB debugging when it starts
s=$(state)
echo "      $s"
has "still device owner" "$(field "$s" owner)" True
has "configuration still there" "$(field "$s" name)" '^e2e-01$'
check "accessibility service is connected again" until_ 60 accessible
installs_locked() { [ "$(field "$(state)" missing_rules)" = "['no_debugging_features']" ] || [ "$(field "$(state)" missing_rules)" = "[]" ]; }
check "installations are blocked again" until_ 60 installs_locked

say "Remove from management"
do_ remove >/dev/null; sleep 3
has "no device owner" "$(owners)" 'no owners'
has "the setup is open again" "$(status)" '"finished":false'

fi

complete=yes
