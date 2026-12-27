#!/usr/bin/env python3
"""Throwaway trial, never merged: a phone in a lasting kiosk. It reports what happens, it does not judge."""
import os
import re
import subprocess
import tempfile
import time

from tablet import APP, adb, boot_count, hook, nodes, on_top, reconnect, reset_done, said, set_up, shell, shot, state, until

MATHS = "org.geogebra.android.calculator.suite"  # a stand-in: GeoGebra itself is not in here
folder = tempfile.mkdtemp()


def note(*words): print("RESULT", *words, flush=True)


def newest(pattern):
    import glob
    return sorted(glob.glob(os.environ["ANDROID_HOME"] + pattern), key=lambda path: [int(n) for n in re.findall(r"\d+", path.split("/")[-2])] or [0])[-1]


def stand_in():
    manifest, bare, apk, store = (f"{folder}/{name}" for name in ("AndroidManifest.xml", "bare.apk", "app.apk", "debug.p12"))
    with open(manifest, "w", encoding="utf-8") as f:
        f.write(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{MATHS}">
            <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34" />
            <application android:hasCode="false" android:label="Maths"><activity android:name="android.app.Activity" android:exported="true">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
            </activity></application></manifest>""")
    subprocess.run([newest("/build-tools/*/aapt2"), "link", "-o", bare, "--manifest", manifest, "-I", newest("/platforms/*/android.jar")], check=True)
    subprocess.run([newest("/build-tools/*/zipalign"), "-f", "4", bare, apk], check=True)
    subprocess.run(["keytool", "-genkeypair", "-keystore", store, "-storepass", "e2e-test", "-alias", "e2e", "-keyalg", "RSA", "-dname", "CN=e2e"],
                   check=True, stderr=subprocess.DEVNULL)
    subprocess.run([newest("/build-tools/*/apksigner"), "sign", "--ks", store, "--ks-pass", "pass:e2e-test", apk], check=True)
    return apk


def top():
    lines = [line for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line]
    found = re.search(r"([\w.]+/[\w.$]+)", lines[0]) if lines else None
    return found.group(1) if found else "nothing"


def focus():
    found = re.search(r"mCurrentFocus=Window\{\S+ \S+ ([^}]+)\}", shell("dumpsys window | grep mCurrentFocus"))
    return found.group(1) if found else "nothing"


def pictures(): return len(shell("ls /sdcard/Pictures/Screenshots /sdcard/DCIM/Screenshots 2>/dev/null").split())


apk = stand_in()
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
note("installed", adb("install", "-r", apk).split()[-1:], shell("wm size").strip(), shell("wm density").strip())
set_up({
    "device.json": {"room": "r204", "number": "07"},
    "admin.json": {"password": "e2e-password"},
    "android.json": {"kiosk": {"enabled": True, "packages": [MATHS]}},
}, os.environ["GUPPY_APK"])
note("reset", until(reset_done, 180))
shell("input keyevent HOME")
note("in the kiosk", until(lambda: state().get("lock_task") == 1, 40), "switches", state().get("missing_switches"))
time.sleep(3)
note("start screen shows", said())
off = [n for n in nodes() if n.right > int(re.findall(r"\d+", shell("wm size"))[0])]
note("things beside the screen", len(off))
shot("phone-start")


def back_to_maths():
    shell(f"am start -n {MATHS}/android.app.Activity")
    until(lambda: on_top(MATHS), 10)


ways = {
    "home": "input keyevent HOME", "recent apps": "input keyevent APP_SWITCH", "assistant key": "input keyevent ASSIST",
    "voice assistant key": "input keyevent VOICE_ASSIST", "search key": "input keyevent SEARCH", "camera key": "input keyevent CAMERA",
    "long press on home": "input keyevent --longpress HOME", "long press on power": "input keyevent --longpress POWER",
    "power twice": "input keyevent POWER; input keyevent POWER", "assistant by its page": "am start -a android.intent.action.ASSIST",
    "voice command": "am start -a android.intent.action.VOICE_COMMAND", "web search": "am start -a android.intent.action.WEB_SEARCH --es query 7",
    "notifications": "cmd statusbar expand-notifications", "quick settings": "cmd statusbar expand-settings",
    "browser": "am start -a android.intent.action.VIEW -d https://example.org", "settings": "am start -a android.settings.SETTINGS",
    "dialler": "am start -a android.intent.action.DIAL", "calculator": "am start -a android.intent.action.MAIN -c android.intent.category.APP_CALCULATOR",
    "files": "am start -a android.intent.action.OPEN_DOCUMENT -t '*/*'",
}
for name, command in ways.items():
    shell("input keyevent WAKEUP")
    back_to_maths()
    said_ = shell(command).strip().splitlines()
    time.sleep(2.5)
    note(f"way out: {name}:", "page", top(), "| focus", focus(), "|", (said_ or [""])[-1][:110])
    shell("cmd statusbar collapse; input keyevent WAKEUP; input keyevent BACK")
before = pictures()
back_to_maths()
shell("input keyevent SYSRQ")
time.sleep(4)
note("screenshot by the key:", pictures() - before, "new")
note("clipboard and keyboard:", shell("settings get secure default_input_method").strip())
note("safe mode closed:", "no_safe_boot" in shell("dumpsys user"), "| bluetooth on:", shell("settings get global bluetooth_on").strip())

# The moment after the start: somebody tries to open the settings without a pause.
back_to_maths()
boot = boot_count()
adb("reboot")
time.sleep(8)
began, seen, opened = time.monotonic(), [], 0
while time.monotonic() - began < 150:
    text = shell("am start -a android.settings.SETTINGS 2>&1 | tail -1; dumpsys activity activities | grep -E 'ResumedActivity|mLockTaskModeState' | head -4; getprop sys.boot_completed")
    if "ockTaskModeState" not in text:
        time.sleep(0.4)
        continue
    page = re.search(r"ResumedActivity.*?([\w.]+/[\w.$]+)", text)
    now = (re.search(r"mLockTaskModeState=(\w+)", text).group(1), page.group(1) if page else "nothing", text.strip()[-1:])
    if not seen or seen[-1][1] != now:
        seen.append((round(time.monotonic() - began, 1), now))
    if now[0] == "LOCKED" and time.monotonic() - began > 60:
        break
for moment, now in seen:
    note(f"after the restart {moment:5} s:", *now)
reconnect(boot + 1)
note("reset", until(reset_done, 180), "in the kiosk", until(lambda: state().get("lock_task") == 1, 60), top())
shell("am start -a android.settings.SETTINGS")
time.sleep(3)
note("settings afterwards:", top())
print(shell("logcat -d -v time -s Guppy:* ActivityTaskManager:I | grep -i 'lock\\|settings' | tail -30"))
note("complete")
os._exit(0)
