#!/usr/bin/env bash
# Trial: how the notice "Blocked by your IT admin" looks to an accessibility service. Without Guppy.
adb root >/dev/null; sleep 3; adb wait-for-device
adb shell getprop ro.build.version.sdk
look() {
    echo "== $1"
    adb shell input keyevent HOME; sleep 2
    (timeout 14 adb shell uiautomator events > events.txt 2>&1 &)
    sleep 5
    adb shell "$2" 2>&1 | tail -2; sleep 6
    grep -E "TYPE_WINDOW_STATE_CHANGED" events.txt | grep -i settings | cut -c1-900
    sleep 4
    adb shell "uiautomator dump /sdcard/n.xml >/dev/null 2>&1; cat /sdcard/n.xml" | grep -oE 'text="[^"]*" resource-id="[^"]*" class="[^"]*" package="[^"]*"' | grep -vE 'text="" resource-id=""'
    adb shell "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'"
}
look "the notice" "am start -a android.settings.SHOW_ADMIN_SUPPORT_DETAILS"
look "for one rule" "am start -a android.settings.SHOW_ADMIN_SUPPORT_DETAILS --es android.app.extra.RESTRICTION no_modify_accounts"
look "another dialog of the settings" "am start -a android.bluetooth.adapter.action.REQUEST_ENABLE"
look "a page" "am start -a android.settings.SETTINGS"
true
