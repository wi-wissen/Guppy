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
after_restart() {
    timeout 60 adb reboot; sleep 15; timeout 300 adb wait-for-device; until_ 240 booted; root
    if until_ 150 answers; then
        sleep 20; until_ 240 reset_done; s=$(state)
        echo "note  $1: starts again; $(flags), owner $(field "$s" owner), reset $(field "$s" reset_failures), rules $(field "$s" policy_failures), $(page)"
        return
    fi
    echo "note  $1: DOES NOT START AGAIN; $(flags)"
    echo "      boot_completed=$(sh_ getprop sys.boot_completed) bootanim=$(sh_ getprop init.svc.bootanim) $(page) $(owners | tr '\n' ' ' | cut -c1-200)"
    sh_ dumpsys user | grep -E 'State:|UserInfo' | head -5
    sh_ "dumpsys activity activities" | grep -E 'ResumedActivity|mFocusedApp|topDisplay' | head -8 | cut -c1-200
    sh_ "logcat -d -b crash -v time" | tail -40 | cut -c1-260 | sed 's/^/      > /'
    sh_ "logcat -d -v time" | grep -iE 'FallbackHome|HomeActivity|no home|Guppy|has died|FATAL|watchdog|START u0' | tail -50 | cut -c1-260 | sed 's/^/      + /'
}
say "Trial: $(sh_ getprop ro.build.version.release)"
sh_ logcat -c
answer=$(do_ suspend --es package com.android.settings)
echo "note  suspend answers: $answer, $(flags)"
if [ "$answer" = "[]" ]; then
    sh_ am start -a android.settings.SETTINGS >/dev/null 2>&1; sleep 3; look "suspended, SETTINGS"; sh_ input keyevent HOME
    sh_ cmd statusbar expand-settings; sleep 3; tap_id 'content-desc="Open settings'; sleep 4; look "suspended, gear"; sh_ cmd statusbar collapse; sh_ input keyevent HOME
    for n in 1 2 3; do after_restart "suspended, restart $n"; done
    do_ suspend --es package com.android.settings --ez on false >/dev/null
fi
echo "note  hide answers: $(do_ hide --es package com.android.settings), $(flags)"
sh_ am start -a android.settings.SETTINGS >/dev/null 2>&1; sleep 3; look "hidden, SETTINGS"
for n in 1 2 3 4 5; do after_restart "hidden, restart $n"; done
