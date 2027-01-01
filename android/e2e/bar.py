#!/usr/bin/env python3
"""Guppy's own bar in the place of Android's: on the start screen, and above other apps with and without the accessibility service.

    GUPPY_APK      the test build
    ANDROID_HOME   the Android SDK, for an app below the bar
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator. uiautomator stops the accessibility service while it looks, so while that is on only the names of the
windows tell what is there, see TopPanel.
"""
import os
import re
import tempfile
import time

from tablet import (APP, Picture, Teacher, adb, build_app, check, close, end, find, hook, on_top, reset_done, said, say, school_key, sees, set_up, shade, shell, shot, state,
                    tap, until, windows)

READER = "org.example.reader"
BOTH = "Notifications and quick settings"
LISTENER = f"{APP}/.notices.NoticeListener"
key = school_key(tempfile.mkdtemp())


def reader():
    """A page that writes down what happens to it, and can fill the whole screen."""
    folder = tempfile.mkdtemp()
    os.makedirs(f"{folder}/src")
    with open(f"{folder}/src/Main.java", "w", encoding="utf-8") as f:
        f.write(f"""package {READER}; import android.view.*; import android.graphics.*; import android.app.*; import android.content.*; import android.os.*;
            public class Main extends Activity {{
              static void log(String what) {{ android.util.Log.i("E2eReader", what); }}
              protected void onCreate(Bundle b) {{ super.onCreate(b);
                View page = new View(this) {{
                  final Paint ink = new Paint(1);
                  protected void onDraw(Canvas c) {{ float dp = getResources().getDisplayMetrics().density; ink.setColor(Color.rgb(32, 33, 36)); ink.setTextSize(28 * dp);
                    c.drawText("Light and shadow", 120 * dp, 110 * dp, ink); ink.setTextSize(16 * dp);
                    for (int i = 0; i < 18; i++) c.drawText("Light travels in straight lines until something stands in its way. Behind it lies a shadow.", 120 * dp, (160 + 32 * i) * dp, ink); }}
                  public boolean onTouchEvent(MotionEvent e) {{ if (e.getAction() == 0) log("down " + (int) e.getRawX() + " " + (int) e.getRawY()); return true; }} }};
                page.setBackgroundColor(Color.WHITE); setContentView(page); getWindow().setDecorFitsSystemWindows(false);
                getWindow().getInsetsController().setSystemBarsAppearance(8, 8); full(getIntent()); }}
              protected void onNewIntent(Intent i) {{ full(i); }}
              void full(Intent i) {{ WindowInsetsController c = getWindow().getInsetsController();
                if (i.getBooleanExtra("full", false)) {{ c.setSystemBarsBehavior(2); c.hide(WindowInsets.Type.systemBars()); }} else c.show(WindowInsets.Type.systemBars()); }}
              protected void onPause() {{ super.onPause(); log("paused"); }}
            }}""")
    return build_app(folder, READER, '<application android:label="Reader" android:theme="@android:style/Theme.DeviceDefault.Light.NoActionBar"><activity android:name=".Main" '
                     'android:exported="true" android:launchMode="singleTask"><intent-filter><action android:name="android.intent.action.MAIN" />'
                     '<category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity></application>', f"{folder}/src")


def read(full=False):
    shell(f"am start -n {READER}/.Main --ez full {str(full).lower()}")
    if not until(lambda: on_top(READER)):
        check("the app below the bar is open", False, shell("logcat -d -s AndroidRuntime:E | tail -20"))
    time.sleep(1.5)


def seen():
    return re.findall(r"E2eReader: (.*)", shell("logcat -d -v tag -s E2eReader"))


def forget():
    shell("logcat -c")


def names():
    """What can be seen of ours."""
    return sorted({name for name, display, _ in windows() if display == "0" and name != "watcher"})


def middle(kind):
    left, top, right, bottom = next((place for _, display, place in windows(kind) if display == "0"), (0, 0, 0, 0))
    return (left + right) // 2, (top + bottom) // 2


def pull(x):
    """From the very edge, as slow as a finger."""
    shell(f"input swipe {x} 1 {x} {height // 2} 600")
    time.sleep(1.2)


def touch(x, y):
    shell(f"input tap {x} {y}")
    time.sleep(1.2)


def back():
    shell("input keyevent BACK")
    time.sleep(1.2)


def stays_shut(where):
    open_by = []
    for x in (width // 8, width * 7 // 8):
        pull(x)
        open_by += [f"a swipe at {x}"] if shade() else []
        if windows("sheet") or on_top("HomeActivity"):
            back()
    for command in ("expand-notifications", "expand-settings"):
        shell(f"cmd statusbar {command}")
        time.sleep(1.5)
        open_by += [command] if shade() else []
    check(f"{where}: Android's own does not open", not open_by, open_by)


def connect():
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(8):
        found = Teacher(key, "e2e-01")
        if until(lambda: found.state, 8):
            return found
        found.close()
    return found


say("Setup")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
API = int(shell("getprop ro.build.version.sdk"))
installed = adb("install", "-r", reader())
check("an app below the bar", "Success" in installed, installed)
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"}, "classroom.json": {"private_key": private}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
until(lambda: on_top("HomeActivity"), 30)
size = shell("wm size").strip().splitlines()[-1].split()[-1].split("x")
width, height = max(map(int, size)), min(map(int, size))
teacher = connect()
check("a teacher is there", teacher.state, teacher.state)

say("The start screen")
time.sleep(3)
shot("bar-start")
check("the bar says which tablet and who", find("e2e-01 · Guest"), said())
check("above it is nothing of the bar for other apps", names() == [], names())
for x in (width // 8, width // 2, width * 7 // 8):
    pull(x)
    check(f"a swipe from the edge at {x} opens ours", not shade() and sees("Brightness", seconds=5) and find("No notifications"), said())
    if x == width // 2:
        shot("bar-start-open")
    back()
    check("back closes it", not find("Brightness"), said())
# How long Android's own bar lies over ours after the swipe: its signs stand farther to the right.
shell(f"input swipe {width // 2} 1 {width // 2} {height // 2} 600")
began, looks = time.monotonic(), []
while time.monotonic() - began < 8:
    picture = Picture()
    looks.append((time.monotonic() - began, [picture.at(x, y) for x in range(width // 40, width, 6) for y in range(8, 44, 6)]))
gone = next((at for at, look in looks if sum(not close(a, b) for a, b in zip(look, looks[-1][1])) < 8), None)
print(f"note  after the swipe the bar looks as it stays after {gone:.1f} s, first look after {looks[0][0]:.1f} s, {len(looks)} looks", flush=True)
shot("bar-start-open-later")
shell("input keyevent HOME")
time.sleep(1.2)
check("home too", not find("Brightness") and on_top("HomeActivity"), said())
tap("e2e-01 · Guest")
check("a tap on the bar opens it", sees("Brightness"), said())
back()
stays_shut("on the start screen")

say("Another app, without the accessibility service")
service = shell("settings get secure enabled_accessibility_services").strip()
shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS")  # otherwise Guppy switches it on again
shell("settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0")
check("the service is off", until(lambda: not state().get("accessibility"), 20), state())
read()
check("a small tab hangs below Android's bar", until(lambda: windows("tab"), 10), names())
shot("bar-app-tab")
tab = windows("tab")[0][2] if windows("tab") else (0, 0, 0, 0)
print(f"note  the tab covers {tab}")
forget()
touch(*middle("tab"))
check("a tap on it opens both", names() == ["sheet NOTICES CONTROLS"] and sees("Brightness") and find("No notifications"), (names(), said()))
shot("bar-app-open")
check("the app goes on below", "paused" not in seen(), seen())
back()
check("back closes it, and the app is still there", names() != [] and not windows("sheet") and on_top(READER) and "paused" not in seen(), (names(), seen()))
x, y = middle("tab")
shell(f"input swipe {x} {y} {x} {height // 2} 400")
time.sleep(1.2)
check("pulling at it does the same", windows("sheet"), names())
touch(width // 2, height * 9 // 10)
check("a tap beside it closes it", until(lambda: not windows("sheet"), 5), names())
forget()
touch(tab[0] - 60, (tab[1] + tab[3]) // 2)
check("beside the tab the app gets the touch", any(it.startswith("down") for it in seen()), seen())
stays_shut("in an app")
read(full=True)
check("in full screen the tab is gone", until(lambda: not windows("tab"), 5), names())
shot("bar-app-full")
read()
check("and comes back", until(lambda: windows("tab"), 5), names())
touch(*middle("tab"))
shell("input keyevent HOME")
check("home closes it, and nothing of it lies above the start screen", until(lambda: on_top("HomeActivity") and names() == [], 10), names())

say("Blocks, a sign, and somebody watches")
read()
teacher.send(cmd="localsend", on=True)
check("the marks stand in Android's bar", until(lambda: windows("marks"), 15) and windows("marks")[0][2][3] <= tab[1], names())
shot("bar-app-marks")
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
check("in the middle too when the tablet is turned", until(lambda: windows("marks") and abs(middle("marks")[0] - height // 2) < 8 and abs(middle("tab")[0] - height // 2) < 8, 15), windows())
shot("bar-app-turned")
shell("settings put system user_rotation 0")
check("and turned back", until(lambda: windows("marks") and abs(middle("marks")[0] - width // 2) < 8, 15), windows())
teacher.send(cmd="pictures", on=True)
check("somebody watches", teacher.becomes("picture", "ok", 40), teacher.state)
check("the note is there, and it is the way in", until(lambda: windows("note") and not windows("tab"), 10), names())
shot("bar-app-watched")
before = teacher.pictures
touch(*middle("note"))
check("a tap on it opens ours", windows("sheet"), names())
shot("bar-app-watched-open")
check("the note can be read above it, so the teacher sees it too", until(lambda: teacher.pictures > before, 30) and teacher.state.get("picture") == "ok", (teacher.pictures - before, teacher.state))
check("because it is really in the last one", until(lambda: hook("note_in_picture") == "true", 10), hook("note_in_picture"))
check("what is blocked stands there by name", find("LocalSend blocked"), said())
tap("Raise a sign")
tap("Thumbs up")
check("a sign raised there reaches the teacher", teacher.becomes("sign", "thumbs-up", 10), teacher.state)
back()
check("back in the app, and still watched", windows("note") and not windows("sheet") and on_top(READER), names())
read(full=True)
check("the note stays in full screen", windows("note"), names())
read()
shell("input keyevent HOME")
time.sleep(2)
shot("bar-start-watched")
check("on the start screen it stands in the middle of our bar", windows("note") and windows("note")[0][2][1] <= 8, windows())
touch(*middle("note"))
check("and opens ours", sees("Brightness"), said())
shot("bar-start-watched-open")
back()

say("Nothing gets past the lock page and a kiosk")
read()
touch(*middle("note"))
check("open", windows("sheet"), names())
teacher.send(cmd="lock")
check("the lock closes it", until(lambda: state().get("locked_page") and not {"tab", "marks"} & set(names()) and not windows("sheet"), 20), names())
time.sleep(2)
pull(width // 2)
check("a swipe opens nothing on the lock page", not shade() and not windows("sheet") and not find("Brightness"), (names(), said()))
if windows("note"):
    touch(*middle("note"))
    check("nor does the note", not windows("sheet") and not find("Brightness"), (names(), said()))
    shell("input tap 100 900")  # the small menu of signs
shot("bar-locked")
teacher.send(cmd="unlock")
check("unlocked", until(lambda: state().get("locked_page") is False, 20), state())
teacher.send(cmd="pictures", on=False)
check("nobody watches any more", until(lambda: not windows("note"), 20), names())
hook("kiosk", f"--es package {READER} --ei minutes 5")
check("only this app", until(lambda: on_top(READER) and state().get("lock_task") == 1, 30), state())
check("its bar is there", until(lambda: windows("tab"), 10), names())
stays_shut("in a kiosk")
touch(*middle("tab"))
check("ours opens there too", sees("Brightness"), said())
check("without a way to the settings", not find("Settings") and not find("Sign in"), said())
shot("bar-kiosk-open")
back()
check("and back is in the app", on_top(READER) and state().get("lock_task") == 1, state())
hook("kiosk_end")
until(lambda: state().get("lock_task") == 0, 20)

say("Notifications")
read()
shell(f"cmd notification disallow_listener {LISTENER}")
until(lambda: "bound=false" in hook("notices"), 20)
touch(*middle("tab"))
check("without the access it says so", sees("This device cannot show notifications. The access to them is not switched on.", seconds=8), said())
back()
shell(f"cmd notification allow_listener {LISTENER}")

say("Android's settings are open for an admin")
hook("admin")
check("nothing of ours is there", until(lambda: names() == [], 10), names())
# As an admin comes there.
shell("input keyevent HOME")
time.sleep(3)
hook("admin")
shell("am start -a android.settings.SETTINGS")
time.sleep(3)
opened = []
for command in ("expand-notifications", "expand-settings"):
    for _ in range(3):  # Android may need a moment
        shell(f"cmd statusbar {command}")
        time.sleep(1.5)
        if shade():
            opened.append(command)
            break
    shell("cmd statusbar collapse")
    time.sleep(1)
print(f"note  Android's own opens by: {opened}")
if API < 36:  # there the shade is stuck after a swipe over the closed bar in an app, see docs/LOCK-TASK.md
    check("Android's notifications open", "expand-notifications" in opened, opened)
shell("input keyevent HOME")
time.sleep(3)
stays_shut("back on the start screen")

say("Another app, with the accessibility service")
shell(f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS")
shell(f"settings put secure enabled_accessibility_services {service}; settings put secure accessibility_enabled 1")
check("the service is on", until(lambda: state().get("accessibility"), 30), state())
read()
check("the marks stand beside the clock, and no tab hangs there", until(lambda: {"top", "marks"} <= set(names()), 10) and not windows("tab"), names())
check("on the left half", windows("marks") and windows("marks")[0][2][2] < width // 2, windows())
shot("bar-service-marks")
forget()
for x, side, name in ((width // 8, "sheet NOTICES", "notices"), (width * 7 // 8, "sheet CONTROLS", "quick-settings")):
    pull(x)
    check(f"pulled down at {x}: {side}", not shade() and side in names(), names())
    shot(f"bar-service-{name}")
    back()
    check("back closes it", not windows("sheet"), names())
check("the app goes on below", "paused" not in seen(), seen())
stays_shut("in an app with the service")
teacher.send(cmd="pictures", on=True)
check("watched", teacher.becomes("picture", "ok", 40) and until(lambda: windows("note"), 10), names())
shot("bar-service-watched")
touch(*middle("note"))
began = time.monotonic()  # the marks and the strip for the finger go as soon as the sheet is there, which takes the emulator a moment
check("the note opens both", until(lambda: names() == ["note", "sheet NOTICES CONTROLS"], 5), names())
say(f"alone after {time.monotonic() - began:.1f} s")
shot("bar-service-watched-open")
teacher.send(cmd="lock")
check("the lock closes it", until(lambda: state().get("locked_page") and not windows("sheet"), 20), names())
time.sleep(1.5)
pull(width // 8)
check("and it stays closed", not shade() and not windows("sheet") and not windows("top"), names())
teacher.send(cmd="unlock")
until(lambda: state().get("locked_page") is False, 20)
read(full=True)
check("in full screen the app has its upper edge", until(lambda: not windows("top"), 5), names())
teacher.close()
end()
