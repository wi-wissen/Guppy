#!/usr/bin/env bash
# What makes system_server of the Android 17 image die?
APP=io.github.wi_wissen.goldfish
sh_() { timeout 60 adb shell "$@" 2>&1 | tr -d '\r'; }
ss() { sh_ pidof system_server; }
step() { local name=$1 before after; shift; before=$(ss); echo "--- $name"; "$@" 2>&1 | head -12 | cut -c1-220; sleep 8; after=$(ss); echo "    system_server $before -> $after"
    if [ "$before" != "$after" ]; then echo "!!! DIED in: $name"; sh_ "logcat -d -b crash -v time" | tail -60 | cut -c1-260; sh_ "logcat -d -b main,system -v time *:F" | tail -20 | cut -c1-240; sh_ "logcat -d -v time" | grep -E "Watchdog|lowmemory|lmkd|WATCHDOG|Fatal signal|FATAL EXCEPTION IN SYSTEM" | tail -15 | cut -c1-240; sh_ dumpsys dropbox --print system_server_crash | tail -60 | cut -c1-240; sleep 40; fi; }
adb wait-for-device; sh_ getprop ro.build.fingerprint; sh_ "cat /proc/meminfo | head -3; getprop dalvik.vm.heapsize"
step "waiting a minute" sleep 60
step "adb root" adb root; adb wait-for-device
step "accounts" sh_ dumpsys account
step "users" sh_ pm list users
step "list-owners" sh_ dpm list-owners
step "install" timeout 180 adb install -r "$GUPPY_APK"
step "status" sh_ content read --uri content://$APP.setup/status
step "finish refused" sh_ am broadcast -n $APP/.setup.FinishReceiver
step "device owner" sh_ dpm set-device-owner $APP/.admin.AdminReceiver
step "appops" sh_ "cmd appops set $APP PROJECT_MEDIA allow; cmd appops set $APP MANAGE_EXTERNAL_STORAGE allow; pm grant $APP android.permission.WRITE_SECURE_SETTINGS"
step "status 2" sh_ content read --uri content://$APP.setup/status
step "home" sh_ am start -n $APP/.HomeActivity
echo END; sh_ dumpsys dropbox | grep -E "system_server|SYSTEM_TOMB|watchdog" | tail
