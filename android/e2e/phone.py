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


DIALLER = "com.google.android.dialer"


def words(): return [w for w in said() if len(w) > 1][:40]


def try_dialler(when):
    shell("input keyevent HOME"); time.sleep(1); back_to_maths()
    for name, command in {"dial page": "am start -a android.intent.action.DIAL", "dial 5551234": "am start -a android.intent.action.DIAL -d tel:5551234",
                          "call list": "am start -a android.intent.action.VIEW -t vnd.android.cursor.dir/calls", "contacts": "am start -a android.intent.action.VIEW -d content://contacts/people"}.items():
        shell("logcat -c")
        text = shell(command).strip().splitlines()[-1:]
        time.sleep(4)
        note(f"{when}: {name}:", top(), "|", words(), "|", text)
        if name == "dial 5551234":
            node = next((n for n in nodes() if n.clickable and any("dial" == w.lower() or "call" in w.lower() for w in n.words)), None)
            if node:
                shell(f"input tap {node.x} {node.y}"); time.sleep(4)
                note(f"{when}: the call button:", top(), "|", words(), "| calls:", shell("dumpsys telecom | grep -iE 'mState|state=|DIALING|ACTIVE' | head -3").strip()[:200])
                shell("input keyevent ENDCALL"); time.sleep(2); shell("input keyevent WAKEUP")
        shell("input keyevent HOME"); time.sleep(1); back_to_maths()


try_dialler("as it is")
for key in ("no_outgoing_calls", "no_sms"): note("rule", key, hook("rule", f"--es key {key}"), key in shell("dumpsys user"))
try_dialler("with the rules")
shell("am start -a android.intent.action.DIAL -d tel:112"); time.sleep(3)
node = next((n for n in nodes() if n.clickable and any("dial" == w.lower() or "call" in w.lower() for w in n.words)), None)
if node: shell(f"input tap {node.x} {node.y}"); time.sleep(4)
note("112 with the rules:", bool(node), top(), "|", words(), "|", shell("dumpsys telecom | grep -iE 'emergency|DIALING|ACTIVE' | head -4").strip()[:300])
shell("input keyevent ENDCALL"); time.sleep(2); shell("input keyevent WAKEUP; input keyevent HOME"); time.sleep(1); back_to_maths()

WITHOUT = 1 | 4 | 16  # SYSTEM_INFO, HOME, GLOBAL_ACTIONS: the kiosk without KEYGUARD
def keyguard(): return re.findall(r"(?:isKeyguardShowing|mKeyguardShowing|KeyguardShowing)=(\w+)", shell("dumpsys activity activities; dumpsys window"))[:3]
note("lock screen before:", keyguard(), "features", hook("features", f"--es package {MATHS} --ei flags {WITHOUT}")); time.sleep(2)
note("still in the kiosk:", state().get("lock_task"), top())
try_dialler("without the lock screen flag")
shell("input keyevent SLEEP"); time.sleep(3); shell("input keyevent WAKEUP"); time.sleep(3)
note("screen off and on:", top(), "lock screen", keyguard(), "kiosk", state().get("lock_task"))
hook("features", f"--es package {MATHS} --ei flags {WITHOUT | 32}"); time.sleep(2); note("flag back:", top(), keyguard())

back_to_maths()
shell("input keyevent SYSRQ"); time.sleep(1.5)
note("screenshot: on the screen", words()); shot("phone-screenshot")
for word in ("Edit", "Share", "Edit screenshot", "Share screenshot"):
    node = next((n for n in nodes() if word in n.words), None)
    if not node: continue
    shell(f"input tap {node.x} {node.y}"); time.sleep(4); note(f"screenshot: {word} leads to", top(), "| focus", focus(), "|", words()[:12]); break
note("screenshot files:", shell("find /sdcard -iname '*screenshot*' 2>/dev/null").split())
hook("reset"); time.sleep(5); note("reset", until(reset_done, 120)); note("screenshot files after the reset:", shell("find /sdcard -iname '*screenshot*.png' 2>/dev/null").split())
note("complete")
os._exit(0)
