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

echo "note  size $(sh_ wm size)"; echo "note  gaps $(do_ gaps)"
sh_ input keyevent HOME; sleep 2

say "A: open, as #49 leaves it"
flags; notify 1
try_open "open, start screen" a-start
sh_ cmd statusbar expand-settings; sleep 3; echo "      tiles: $(descs)"
picture a-tiles 0 0 1000 1000 900
echo "note  before: $(wifi)"
tap_part() { # touches the first element whose description or text begins like this
    local at; at=$(sh_ "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml" | grep -oE '<node [^>]*>' | grep -iE -m1 "(content-desc|text)=\"$1" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9\n' ' ')
    [ -n "$at" ] && { set -- $at; sh_ input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); }
}
for tile in 'Wi-?Fi' 'Internet' 'Airplane|Flight' 'Bluetooth' 'Do Not Disturb|Modes' 'Location' 'Power|Show power'; do
    sh_ cmd statusbar expand-settings; sleep 2
    if tap_part "($tile)"; then sleep 3; echo "note  tile $tile: $(shade); $(wifi); bt=$(sh_ settings get global bluetooth_on) zen=$(sh_ settings get global zen_mode) loc=$(sh_ settings get secure location_mode)"; echo "      $(descs | cut -c1-500)"; else echo "note  tile $tile: not there"; fi
    sh_ input keyevent BACK; sh_ cmd statusbar collapse; sleep 1
done
sh_ input keyevent HOME; sleep 2

sound() {
    sh_ input keyevent VOLUME_UP; sleep 1; echo "note  $1, volume key: music $(sh_ cmd media_session volume --stream 3 --get | grep -m1 'volume is')"
    picture "$2-volume" 0 0 1000 1000 700
    sh_ am start -a android.settings.panel.action.VOLUME >/dev/null; sleep 3; echo "note  $1, volume panel of the settings: $(top)"; picture "$2-volume-panel" 0 0 1000 1000 700
    sh_ input keyevent HOME; sleep 2
}
sound open a

camera_on() {
    for right in CAMERA RECORD_AUDIO; do sh_ pm grant com.android.camera2 android.permission.$right >/dev/null; done
    sh_ am start -a android.media.action.STILL_IMAGE_CAMERA; sleep 8
    echo "note  $1, camera: $(top)"; sh_ dumpsys media.camera | grep -E 'Active Camera|Client Package|No active' | head -3 | sed 's/^/      /'
    picture "$2-camera" 0 0 1000 120 1300
    sh_ input keyevent HOME; sleep 2
}
camera_on open a

timer() {
    sh_ am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 6 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null
    sleep 1; sh_ input keyevent HOME; sleep 9; echo "note  $1, a timer rang: $(top)"; picture "$2-timer" 0 0 1000 1000 800
    sh_ am force-stop com.google.android.deskclock; sh_ am force-stop com.android.deskclock; sh_ input keyevent HOME; sleep 2
}
timer open a

screen() {
    echo "note  $1, recording: $(do_ record --ez on true)"; sleep 4
    echo "note  recording $(field "$(state)" recording)"; picture "$2-recording" 0 0 1000 250 1300
    # From Android 15 on a chip ends the recording with two touches.
    echo "      $(descs | cut -c1-300)"
    do_ record --ez on false >/dev/null; sleep 2
}
screen open a

say "B: closed"
echo "note  accepted: $(do_ panel --ez closed true)"; sleep 2; flags
notify 2; picture b-notified 0 0 1000 120 1300
try_open "closed, start screen" b-start
sh_ monkey -p "$VICTIM" -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 4
try_open "closed, in an app" b-app
sh_ am start -n $APP/.E2eFieldActivity >/dev/null; sleep 3
try_open "closed, in our field page" b-field
sh_ input keyevent HOME; sleep 2
sound closed b; camera_on closed b; timer closed b; screen closed b

say "Lock page, kiosk"
do_ lock >/dev/null; sleep 5; flags; try_open "lock page" c-lock
do_ unlock >/dev/null; sleep 5; echo "note  lock task $(field "$(state)" lock_task)"; flags; try_open "after the lock page" c-unlocked
do_ kiosk --es package "$VICTIM" >/dev/null; sleep 5; flags; try_open "kiosk" c-kiosk
do_ kiosk_end >/dev/null; sleep 5; echo "note  lock task $(field "$(state)" lock_task)"; flags; try_open "after the kiosk" c-kiosk-ended

say "Sleep"
sh_ input keyevent SLEEP; sleep 3; sh_ input keyevent WAKEUP; sleep 3; try_open "after waking" c-wake

say "The status bar crashes"
sh_ 'kill -9 $(pidof com.android.systemui)'; sleep 15; flags; try_open "after a crash" c-crash

say "A monitor"
sh_ settings put global overlay_display_devices 1280x720/160; sleep 8
sh_ dumpsys display | grep -oE 'mDisplayId=[0-9]+' | sort -u | tr '\n' ' '; echo
sh_ dumpsys window windows | grep -E 'Window #.*(StatusBar|Taskbar|NavigationBar|NotificationShade|Shade)' | cut -c1-140 | sed 's/^/      /'
try_open "with a monitor" d-monitor
picture d-monitor-all 0 0 1000 1000 1100
display=$(sh_ dumpsys display | grep -oE 'mDisplayId=[0-9]+' | grep -oE '[0-9]+' | sort -n | tail -1)
sh_ input -d "$display" swipe 1100 2 1100 600 250; sleep 2; echo "note  swipe on display $display: $(sh_ dumpsys window | grep mCurrentFocus | tr -s ' ' | tr '\n' ' ')"
picture d-monitor-swiped 0 0 1000 1000 1100
sh_ settings delete global overlay_display_devices >/dev/null; sleep 5

say "A restart"
do_ keep_usb >/dev/null
timeout 60 adb reboot; sleep 15; timeout 300 adb wait-for-device; until_ 240 booted; root; until_ 150 answers
flags; echo "note  right after the start: $(shade)"
until_ 240 reset_done; sleep 5; flags; try_open "after a restart" e-restart
sh_ input keyevent HOME; sleep 2; try_open "after a restart, start screen" e-home

say "Open again"
echo "note  accepted: $(do_ panel --ez closed false)"; sleep 2; flags; try_open "open again" f-open
ok "the trial is over"
