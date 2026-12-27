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


WITHOUT = 1 | 4 | 16  # SYSTEM_INFO, HOME, GLOBAL_ACTIONS: the kiosk without KEYGUARD


def words(): return [w for w in said() if len(w) > 1][:30]


def attempts(when):
    """Every task of the phone app is gone before each try: one that Android has let in once stays allowed."""
    for name, command in {"dial page": "am start -a android.intent.action.DIAL", "dial 112": "am start -a android.intent.action.DIAL -d tel:112",
                          "emergency page": "am start -a com.android.phone.EmergencyDialer.DIAL",
                          "emergency page, by name": "am start -n com.android.phone/.EmergencyDialer"}.items():
        for package in ("com.google.android.dialer", "com.android.dialer"): shell(f"am force-stop {package}")
        shell("input keyevent HOME"); time.sleep(1); back_to_maths()
        tasks = shell("dumpsys activity activities | grep -cE 'Task.*(dialer|EmergencyDialer)'").strip()
        text = shell(command).strip().splitlines()[-1:]
        time.sleep(4)
        note(f"{when}: {name}: {top()} | tasks before: {tasks} |", words()[:14], "|", text)
    shell("input keyevent HOME"); time.sleep(1); back_to_maths()
    shell("input keyevent --longpress POWER"); time.sleep(3)
    menu = words(); note(f"{when}: power menu:", focus(), menu)
    node = next((n for n in nodes() if any("emergency" in w.lower() for w in n.words)), None)
    if node:
        shell(f"input tap {node.x} {node.y}"); time.sleep(4); note(f"{when}: emergency in the power menu:", top(), "|", words()[:14])
    shell("input keyevent BACK; input keyevent HOME"); time.sleep(1)


for key in ("no_outgoing_calls", "no_sms"): hook("rule", f"--es key {key}")
hook("features", f"--es package {MATHS} --ei flags {WITHOUT}"); time.sleep(2)
note("in the kiosk without the flag:", state().get("lock_task"), top())
attempts("without the flag")
hook("features", f"--es package {MATHS} --ei flags {WITHOUT | 32}"); time.sleep(2)
attempts("with the flag")


def files(): return shell("find /sdcard/ -iname '*screenshot*' -type f 2>/dev/null").split()


shell("input keyevent HOME"); time.sleep(1); back_to_maths()
note("screenshots before:", files())
shell("input keyevent SYSRQ"); time.sleep(1.5)
picture = next((n for n in nodes() if any("screenshot" in w.lower() for w in n.words) and not any(k in " ".join(n.words) for k in ("Edit", "Share", "Dismiss"))), None)
note("on the screen:", words())
for name in ("Share", "Edit"):
    node = next((n for n in nodes() if any(w.startswith(name) for w in n.words)), None)
    if node:
        shell(f"input tap {node.x} {node.y}"); time.sleep(4); note(f"{name} leads to", top(), "| focus", focus(), "|", words()[:12])
    shell("input keyevent BACK; input keyevent HOME"); time.sleep(1); back_to_maths(); shell("input keyevent SYSRQ"); time.sleep(1.5)
time.sleep(5); note("screenshots after:", files())
hook("reset"); time.sleep(5); note("reset", until(reset_done, 120)); note("screenshots after the reset:", files())
note("complete")
os._exit(0)
