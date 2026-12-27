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


opens() { sh_ cmd statusbar expand-settings; sleep 2; local f; f=$(sh_ dumpsys window | grep mCurrentFocus | grep -c NotificationShade); echo "note  $1: open=$f"; sh_ cmd statusbar collapse; sleep 1; }
close_() { do_ panel --ez closed true >/dev/null; sleep 2; }
open_() { do_ panel --ez closed false >/dev/null; sleep 2; }
swipe_() { sh_ input swipe 1900 3 1900 1300 250; sleep 1; sh_ input swipe 1900 3 1900 1300 250; sleep 1; }
state_() { sh_ "dumpsys activity service com.android.systemui/.SystemUIService" | grep -iE 'mTracking|mInstantExpanding|mExpandedFraction|mPanelExpanded|mIsExpanding|barState|shadeExpan|mStatusBarState|isShadeInteracting|mQsTracking|expandImmediate|mTouchDisabled|mClosing' | sort | uniq | head -40 | cut -c1-160 | sed 's/^/      ~ /'; }
sh_ pm grant $APP android.permission.CAMERA
sh_ input keyevent HOME; sleep 2
say "What keeps it closed"
opens "at first"; state_
close_; opens "closed, by command only"; open_; opens "opened again"
close_; sh_ cmd statusbar expand-notifications; sleep 2; sh_ cmd statusbar collapse; sleep 1; open_; opens "after a command for notifications"
close_; swipe_; open_; opens "after swipes on a closed one"; state_; sleep 5; opens "five seconds later"; swipe_; echo "note  by swipes: $(shade)"; sh_ cmd statusbar collapse; sleep 1
sh_ input tap 1280 700; sleep 1; opens "after a touch below"
sh_ input keyevent SLEEP; sleep 3; sh_ input keyevent WAKEUP; sleep 3; opens "after the screen was off"
close_; opens "closed once more"; open_; opens "and open once more"

say "Camera"
camera() { echo "note  $1, camera opened: $(do_ camera --ez on true)"; sleep 2; picture "$2-2" 600 0 1000 60 1000; sleep 6; sh_ dumpsys appops --package $APP | grep -A3 -E '^ *CAMERA' | head -6; picture "$2-8" 600 0 1000 60 1000; do_ camera --ez on false >/dev/null; sleep 3; }
open_; camera open a; close_; camera closed b

say "Timer"
sounding() { sh_ dumpsys audio | grep -E 'state:started' | grep -c 'USAGE_ALARM'; }
sh_ am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 6 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null; sleep 1; sh_ input keyevent HOME; sleep 10
echo "note  ringing: $(sounding)"
clock=com.google.android.deskclock; sh_ pm path $clock | grep -q package: || clock=com.android.deskclock
sh_ monkey -p $clock -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 6
if tap_part 'Timer"'; then sleep 3; fi
echo "note  $(descs)"; picture t-clock 0 0 1000 1000 700
tap_part 'Stop"' ; sleep 3; echo "note  after its button: ringing $(sounding)"; picture t-stopped 0 0 1000 1000 600
sh_ am force-stop $clock; sh_ input keyevent HOME; sleep 2

say "A download in the browser"
mkdir -p "$OUT/web"; printf '<style>a{position:fixed;inset:0;background:#0cf}</style><a href=paper.pdf download>save</a>' > "$OUT/web/index.html"; printf '%%PDF-1.4 e2e' > "$OUT/web/paper.pdf"
(cd "$OUT/web" && exec python3 -m http.server 8099 >/dev/null 2>&1) & server=$!
sleep 2
sh_ "echo '_ --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome; am force-stop com.android.chrome"
sh_ pm grant com.android.chrome android.permission.WRITE_EXTERNAL_STORAGE >/dev/null 2>&1
sh_ am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d http://10.0.2.2:8099/ com.android.chrome >/dev/null; sleep 20
tap_part 'No thanks' && sleep 3
if [ "$API" -lt 31 ]; then sh_ input tap 60 120; sh_ input tap 45 275; else sh_ input tap 1280 900; fi
sleep 2; picture d-1 0 0 1000 1000 800; sleep 2; echo "note  $(descs)"; picture d-3 0 0 1000 1000 800
echo "note  file: $(sh_ ls /sdcard/Download | tr '\n' ' ')"
kill $server
ok "the trial is over"
