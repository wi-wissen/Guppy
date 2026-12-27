# Trial, not for main: what Android's status bar and quick settings do on a pupil tablet, open and closed.
pip3 install --quiet --break-system-packages pillow >/dev/null 2>&1 || pip3 install --quiet pillow
# The log is all that can be read afterwards, so small pictures go into it.
picture() { # name, left top right bottom in thousandths, width
    timeout 30 adb exec-out screencap -p > "$OUT/$1.png"
    python3 - "$OUT/$1.png" "$1" "$2" "$3" "$4" "$5" "$6" <<'PY'
import base64, io, sys
from PIL import Image
image = Image.open(sys.argv[1]).convert("RGB")
l, t, r, b, width = map(int, sys.argv[3:])
image = image.crop((image.width * l // 1000, image.height * t // 1000, image.width * r // 1000, image.height * b // 1000))
if image.width > width: image = image.resize((width, max(1, image.height * width // image.width)))
out = io.BytesIO(); image.save(out, "JPEG", quality=55)
text = base64.b64encode(out.getvalue()).decode()
for at in range(0, len(text), 3000): print(f"PIC {sys.argv[2]} {text[at:at + 3000]}")
PY
}
shade() { sh_ dumpsys window | grep -m1 mCurrentFocus | grep -oE 'NotificationShade|StatusBar|[a-z0-9_.]+/[A-Za-z0-9_.$]+|null' | head -1; }
flags() { sh_ dumpsys statusbar | grep -E 'mDisabled[12]|disabled[12]=|pkg=android' | tr -s ' ' | head -6 | sed 's/^/      . /'; }
descs() { sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '(text|content-desc)="[^"]+"' | sed 's/^[^"]*"//;s/"$//' | sort -u | tr '\n' '|' | cut -c1-1500; echo; }
try_open() { # name of the place
    sh_ cmd statusbar expand-notifications; sleep 2; echo "note  $1, notifications by command: $(shade)"
    sh_ cmd statusbar collapse; sleep 1
    sh_ cmd statusbar expand-settings; sleep 2; echo "note  $1, quick settings by command: $(shade)"
    sh_ cmd statusbar collapse; sleep 1
    sh_ input swipe 1900 3 1900 1300 250; sleep 1; sh_ input swipe 1900 3 1900 1300 250; sleep 2; echo "note  $1, two swipes: $(shade)"
    picture "$2" 0 0 1000 500 900
    sh_ cmd statusbar collapse; sleep 1
}
wifi() { echo "wifi_on=$(sh_ settings get global wifi_on) airplane=$(sh_ settings get global airplane_mode_on) $(sh_ cmd wifi status | grep -m1 -E 'connected')"; }
notify() { sh_ "cmd notification post -t 'A download' trial$1 'finished'" >/dev/null; sleep 2; }

tap_part() { # touches the first element whose description or text begins like this
    local at; at=$(sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '<node [^>]*>' | grep -iE -m1 "(content-desc|text)=\"$1" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9\n' ' ')
    [ -n "$at" ] && { set -- $at; sh_ input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); }
}
timer() {
    sh_ am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 6 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null
    sleep 1; sh_ input keyevent HOME; sleep 9; echo "note  $1, a timer rang: $(top)"; picture "$2-timer" 0 0 1000 1000 800
    sh_ am force-stop com.google.android.deskclock; sh_ am force-stop com.android.deskclock; sh_ input keyevent HOME; sleep 2
}

ui() { sh_ "dumpsys activity service com.android.systemui/.SystemUIService" | grep -iE 'panelsEnabled|isShadeEnabled|isQsEnabled|shadeEnabled|qsEnabled|mDisabled|disabled1|disabled2|userSetup|provisioned|isDeviceEntered|expansionEnabled|qsExpansionEnabled' | sort | uniq | head -40 | cut -c1-200 | sed 's/^/      ~ /'; }
opens() { sh_ cmd statusbar expand-settings; sleep 2; echo "note  $1: $(sh_ dumpsys window | grep mCurrentFocus | tr -s ' ' | tr '\n' ' ')"; sh_ cmd statusbar collapse; sleep 1; }
camera() { echo "note  $1, camera opened: $(do_ camera --ez on true)"; sleep 5; sh_ dumpsys media.camera | grep -E 'Client Package Name|Device .* is (open|closed)|Active Camera' | head -4; picture "$2" 0 0 1000 120 1400; do_ camera --ez on false >/dev/null; sleep 2; }
sh_ pm grant $APP android.permission.CAMERA
sh_ input keyevent HOME; sleep 2
say "A: open"; opens "at first"; camera open a-camera
do_ panel --ez closed true >/dev/null; sleep 2
say "B: closed"; opens closed; camera closed b-camera; timer closed b
timer_app() { sh_ am start -a android.intent.action.SHOW_TIMERS >/dev/null; sleep 4; echo "note  the clock: $(top)"; picture b-clock 0 0 1000 1000 800; sh_ input keyevent HOME; sleep 2; }
sh_ am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 5 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null; sleep 1; sh_ input keyevent HOME; sleep 7; timer_app
sh_ am force-stop com.google.android.deskclock
sh_ input keyevent VOLUME_UP; sleep 1; picture b-vol 0 0 1000 1000 500
if [ "$API" -ge 34 ]; then sh_ input tap 2473 1055; else sh_ input tap 2473 1023; fi; sleep 4
echo "note  more in the volume panel: $(top)"; descs; picture b-vol-more 0 0 1000 1000 900
sh_ input keyevent HOME; sleep 2

say "Restart while closed"
do_ keep_usb >/dev/null
timeout 60 adb reboot; sleep 15; timeout 300 adb wait-for-device; until_ 240 booted; root; until_ 150 answers; until_ 240 reset_done; sleep 5
opens "closed after the restart"
do_ panel --ez closed false >/dev/null; sleep 2; flags; ui
for n in 1 2 3; do opens "opened after the restart, try $n"; sleep 4; done
sh_ input tap 20 400; sleep 1; sh_ input keyevent HOME; sleep 3; opens "after a touch and home"
picture c-home 0 0 1000 500 900; ui
sh_ input keyevent SLEEP; sleep 3; sh_ input keyevent WAKEUP; sleep 3; opens "after waking"
do_ panel --ez closed true >/dev/null; sleep 2; do_ panel --ez closed false >/dev/null; sleep 2; opens "after closing and opening once more"
sh_ 'kill -9 $(pidof com.android.systemui)'; sleep 15; opens "after a new status bar"

say "Restart while open"
do_ keep_usb >/dev/null
timeout 60 adb reboot; sleep 15; timeout 300 adb wait-for-device; until_ 240 booted; root; until_ 150 answers; until_ 240 reset_done; sleep 5
flags; opens "open all the time, after the restart"; ui
sh_ input tap 20 400; sleep 1; sh_ input keyevent HOME; sleep 3; opens "after a touch and home"
ok "the trial is over"
