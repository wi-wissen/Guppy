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



do_ panel --ez closed true >/dev/null
sh_ pm grant $APP android.permission.RECORD_AUDIO; sh_ cmd appops set $APP RECORD_AUDIO allow
sh_ input keyevent HOME; sleep 2
mic() { echo "note  $1, microphone: $(do_ mic --ez on true)"; sleep 2; picture "$2-2" 600 0 1000 60 1000; sleep 6; picture "$2-8" 600 0 1000 60 1000; do_ mic --ez on false >/dev/null; sleep 3; }
say "Microphone"
mic closed m-closed; do_ panel --ez closed false >/dev/null; sleep 2; mic open m-open; do_ panel --ez closed true >/dev/null; sleep 2

say "Silencing a timer"
sounding() { sh_ dumpsys audio | grep -E 'state:started' | grep -c 'USAGE_ALARM'; }
clock=com.google.android.deskclock; sh_ pm path $clock | grep -q package: || clock=com.android.deskclock
sh_ am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 6 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null; sleep 1; sh_ input keyevent HOME; sleep 10
echo "note  ringing: $(sounding), in front: $(top)"
if [ "$API" -ge 34 ]; then
    sh_ monkey -p $clock -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 6; picture t-before 0 0 1000 1000 700
    sh_ input tap 2206 1065
else
    picture t-before 0 0 1000 1000 700; sh_ input tap 1280 1416
fi
sleep 3; echo "note  after its button: ringing $(sounding)"; picture t-after 0 0 1000 1000 700
sh_ am force-stop $clock; sh_ input keyevent HOME; sleep 2

say "A finished download, over https"
do_ open_usb >/dev/null; sleep 2
[ -n "${BRAVE:-}" ] && echo "note  $(timeout 300 adb install "$BRAVE" 2>&1 | tail -1)"
sh_ "echo '_ --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line"
for browser in com.brave.browser com.android.chrome; do
    sh_ "am set-debug-app --persistent $browser; am force-stop $browser"
    for right in WRITE_EXTERNAL_STORAGE READ_EXTERNAL_STORAGE; do sh_ pm grant $browser android.permission.$right >/dev/null 2>&1; done
    sh_ am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.com/ $browser >/dev/null; sleep 25
    picture "$browser-1" 0 0 1000 1000 600
    for word in 'No thanks' 'Not now' 'Maybe later' 'Skip' 'Continue'; do tap_part "$word\"" && { echo "note  touched $word"; sleep 3; }; done
    picture "$browser-2" 0 0 1000 1000 600
    sh_ am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://github.com/octocat/Hello-World/archive/refs/heads/master.zip $browser >/dev/null
    for n in 3 4 5 6; do sleep 3; picture "$browser-$n" 0 0 1000 1000 800; done
    for word in 'Download' 'Allow' 'Keep'; do tap_part "$word\"" && { echo "note  touched $word"; sleep 2; picture "$browser-$word" 0 0 1000 1000 800; }; done
    sleep 4; echo "note  $(descs)"; echo "note  files: $(sh_ ls /sdcard/Download | tr '\n' ' ')"; sh_ "rm -f /sdcard/Download/*.zip"
    sh_ input keyevent HOME; sleep 2
done
ok "the trial is over"
