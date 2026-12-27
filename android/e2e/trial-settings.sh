# Trial, not for main: what does Android do when a device owner closes the settings?
page() { sh_ dumpsys activity activities | grep -E -m1 'ResumedActivity' | grep -oE '[a-z0-9_.]+/[A-Za-z0-9_.$]+' | head -1; }
texts() { sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '(text|content-desc|resource-id)="[^"]+"' | sort -u | tr '\n' ' ' | cut -c1-1500; }
tap_id() { # the middle of the first element whose id or description matches
    sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '<node [^>]*>' | grep -E "$1" | head -1 | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | tr -c '0-9\n' ' ' | while read -r l t r b; do echo "      tap $(((l + r) / 2)) $(((t + b) / 2))"; adb shell input tap $(((l + r) / 2)) $(((t + b) / 2)) </dev/null; done
}
gear() {
    sh_ cmd statusbar expand-settings; sleep 3
    tap_id 'settings_button|content-desc="[^"]*[Ss]ettings'; sleep 4
}
look() { echo "note  $1: $(page)"; }
all() {
    for action in android.settings.SETTINGS android.settings.WIFI_SETTINGS android.settings.ACCESSIBILITY_SETTINGS android.settings.APPLICATION_DETAILS_SETTINGS android.settings.panel.action.INTERNET_CONNECTIVITY android.settings.DISPLAY_SETTINGS android.settings.DATE_SETTINGS android.app.action.SET_NEW_PASSWORD; do
        sh_ input keyevent HOME; sleep 2
        extra=; [ $action = android.settings.APPLICATION_DETAILS_SETTINGS ] && extra="-d package:com.android.chrome"
        sh_ am start -a $action $extra >/dev/null 2>&1; sleep 3
        look "$1, $action"
    done
    echo "      $(texts)"
    sh_ input keyevent HOME; sleep 2; gear; look "$1, gear"; echo "      $(texts)"; sh_ cmd statusbar collapse; sh_ input keyevent HOME; sleep 2
}
say "Trial: settings"
echo "note  settings package: $(sh_ cmd package resolve-activity --brief -a android.settings.SETTINGS | tail -1)"
all "open"
echo "note  suspend answers: $(do_ suspend --es package com.android.settings)"
echo "note  suspended: $(sh_ dumpsys package com.android.settings | grep -oE 'suspended=[a-z]+' | sort -u | tr '\n' ' ')"
all "suspended"
echo "note  accessibility still on: $(field "$(state)" accessibility)"
sh_ cmd statusbar expand-settings; sleep 3; echo "      quick settings: $(texts)"
before=$(sh_ settings get system screen_brightness); sh_ input swipe 1900 260 1500 260 300; sleep 1
echo "note  brightness $before -> $(sh_ settings get system screen_brightness)"
sh_ cmd statusbar collapse
do_ lock >/dev/null; until_ 20 eval '[ "$(field "$(state)" locked_page)" = True ]'; look "locked while suspended"; do_ unlock >/dev/null; sleep 3
do_ capture; echo "note  recording while suspended: $(do_ capture)"
sh_ "logcat -d -b crash" | tail -30 | cut -c1-200
timeout 60 adb reboot; sleep 15; timeout 300 adb wait-for-device; until_ 240 booted; until_ 120 answers; wait_after_lock "restart"; until_ 240 reset_done
echo "note  suspended after the restart: $(sh_ dumpsys package com.android.settings | grep -oE 'suspended=[a-z]+' | sort -u | tr '\n' ' ')"
s=$(state); echo "note  after the restart: accessibility $(field "$s" accessibility), reset $(field "$s" reset_failures), rules $(field "$s" policy_failures)"
echo "note  lift: $(do_ suspend --es package com.android.settings --ez on false)"
all "lifted"
