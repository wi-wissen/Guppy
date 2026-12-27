# Trial, not for main: what does Android do when a device owner closes the settings?
page() { sh_ dumpsys activity activities | grep -E -m1 'ResumedActivity' | grep -oE '[a-z0-9_.]+/[A-Za-z0-9_.$]+' | head -1; }
texts() { sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '(text|content-desc|resource-id)="[^"]+"' | sort -u | tr '\n' ' ' | cut -c1-1500; }
tap_id() { # the middle of the first element whose id or description matches
    sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '<node [^>]*>' | grep -E "$1" | head -1 | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | tr -c '0-9\n' ' ' | while read -r l t r b; do echo "      tap $(((l + r) / 2)) $(((t + b) / 2))"; adb shell input tap $(((l + r) / 2)) $(((t + b) / 2)) </dev/null; done
}
gear() {
    sh_ cmd statusbar expand-settings; sleep 3
    tap_id 'content-desc="Open settings'; sleep 4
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
flags() { sh_ dumpsys package com.android.settings | grep -oE '(suspended|hidden)=[a-z]+' | sort -u | tr '\n' ' '; }
say "Trial: hidden"
sh_ logcat -c
echo "note  suspend answers: $(do_ suspend --es package com.android.settings)"
sh_ "logcat -d -v brief" | grep -iE 'suspend' | head -8 | cut -c1-250 | sed 's/^/      > /'
do_ suspend --es package com.android.settings --ez on false >/dev/null
echo "note  hide answers: $(do_ hide --es package com.android.settings), $(flags)"
sh_ "logcat -d -v brief" | grep -iE 'hidden|hide' | head -8 | cut -c1-250 | sed 's/^/      > /'
all "hidden"
echo "note  accessibility still on: $(field "$(state)" accessibility)"
do_ lock >/dev/null; sleep 5; look "locked while hidden"; do_ unlock >/dev/null; sleep 3
echo "note  recording while hidden: $(do_ capture)"
timeout 60 adb reboot; sleep 15; timeout 300 adb wait-for-device; until_ 240 booted; until_ 120 answers; wait_after_lock "restart"; until_ 240 reset_done
s=$(state); echo "note  after the restart: $(flags), accessibility $(field "$s" accessibility), reset $(field "$s" reset_failures), rules $(field "$s" policy_failures), wifi $(sh_ cmd wifi status | grep -m1 -i connected)"
sh_ "logcat -d -b crash -v brief" | tail -20 | cut -c1-220 | sed 's/^/      > /'
echo "note  lift: $(do_ hide --es package com.android.settings --ez on false), $(flags)"
all "shown again"

say "Trial: single restrictions"
for key in no_config_credentials no_config_date_time no_control_apps no_config_wifi no_config_bluetooth disallow_config_private_dns no_config_tethering no_config_vpn no_config_locale no_airplane_mode no_config_location no_network_reset no_config_mobile_networks no_change_wifi_state; do echo "note  $key: $(do_ restrict --es key $key)"; done
for action in WIFI_SETTINGS DATE_SETTINGS LOCALE_SETTINGS BLUETOOTH_SETTINGS VPN_SETTINGS SECURITY_SETTINGS APPLICATION_SETTINGS TETHER_SETTINGS AIRPLANE_MODE_SETTINGS ACCESSIBILITY_SETTINGS; do
    sh_ input keyevent HOME; sleep 2; sh_ am start -a android.settings.$action >/dev/null 2>&1; sleep 3; look "restricted, $action"
    echo "      $(sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE 'text="[^"]+"' | tr '\n' ' ' | cut -c1-500)"
done
