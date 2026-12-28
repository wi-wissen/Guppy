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

from tablet import (APP, Teacher, adb, build_app, check, end, find, hook, on_top, reset_done, said, say, school_key, sees, set_up, shade, shell, shot, state,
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
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "classroom.json": {"private_key": private}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
until(lambda: on_top("HomeActivity"), 30)
size = shell("wm size").strip().splitlines()[-1].split()[-1].split("x")
width, height = max(map(int, size)), min(map(int, size))
teacher = connect()
check("a teacher is there", teacher.state, teacher.state)

say("An admin on Android 16")
service = shell("settings get secure enabled_accessibility_services").strip()


def look(when):
    said = []
    for command in ("expand-notifications", "expand-settings"):
        shell(f"cmd statusbar {command}")
        time.sleep(2)
        said.append(shade())
        shell("cmd statusbar collapse")
        time.sleep(1)
    print(f"note  {when}: {said}", flush=True)
    return all(said)


def stuck():
    """A swipe in an app over the closed bar, twice as a pupil would."""
    read()
    for x in (width // 8, width * 7 // 8):
        pull(x)
        if windows("sheet"):
            back()


def shade_state():
    dump = shell("dumpsys activity service com.android.systemui/.SystemUIService 2>/dev/null")
    keys = r"(?m)^\s*(.*(?:mPanelExpanded|mTracking\b|mExpanded|isTracking|mClosing|mStatusBarState|disabled1|disabled2|disableFlags|isShadeEnabled|isShadeInteractable|mBarState|expandedFraction|mExpandedFraction|isUserInteracting|legacyExpandImmediate|panelExpansion|isAnyExpanded|mPanelsEnabled|isExpandToQsEnabled|transitionState).*)$"
    return sorted(set(line.strip()[:160] for line in re.findall(keys, dump)))[:40]


REMEDIES = {
    "a real swipe": lambda: pull(width // 3),
    "a minute": lambda: time.sleep(60),
    "HOME and again": lambda: (shell("input keyevent HOME"), time.sleep(3), hook("admin"), time.sleep(2)),
    "all bars hidden and back": lambda: (read(full=True), read()),
    "turned": lambda: (shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1"), time.sleep(4), shell("settings put system user_rotation 0"), time.sleep(4)),
    "the lock page": lambda: (teacher.send(cmd="lock"), time.sleep(6), teacher.send(cmd="unlock"), time.sleep(5), hook("admin"), time.sleep(2)),
    "the lock page once more": lambda: (teacher.send(cmd="lock"), time.sleep(6), teacher.send(cmd="unlock"), time.sleep(5), hook("admin"), time.sleep(2)),
    "a sleep": lambda: (shell("input keyevent SLEEP"), time.sleep(12), shell("input keyevent WAKEUP; wm dismiss-keyguard"), time.sleep(3), hook("admin"), time.sleep(2)),
}
if API < 34:
    print("note  only for Android 16")
    end()
hook("admin"); time.sleep(2); look("before"); fine = shade_state(); shell("input keyevent HOME"); time.sleep(3)
print("note  which swipe does it")
for name, act in {"left with the service": lambda: pull(width // 8), "middle": lambda: pull(width // 2), "right": lambda: pull(width * 7 // 8)}.items():
    read(); act(); print("      ", names(), flush=True)
    if windows("sheet"):
        back()
    hook("admin"); time.sleep(2)
    if not look(name):
        break
    shell("input keyevent HOME"); time.sleep(3)
now = shade_state()
print("note  changed:", [it for it in now if it not in fine], "was", [it for it in fine if it not in now], flush=True)
for name, act in REMEDIES.items():
    act()
    print("      in front:", shell("dumpsys window | grep mCurrentFocus").strip(), "shade already:", shade(), flush=True)
    if look("after " + name):
        read(); shell("input keyevent HOME"); time.sleep(3); read(); pull(width // 8); back(); hook("admin"); time.sleep(2)
        print("note  stuck again:", not look("made so again"), flush=True)
end()
