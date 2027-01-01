#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The name of the tablet in LocalSend: what others in the network are answered, as goldfish-os checks it.

    GUPPY_APK       the test build
    GUPPY_OUT       directory for screenshots and logs (default: e2e-out)

For a fresh emulator with internet: LocalSend comes from F-Droid. The asking device speaks LocalSend's protocol 2.
"""
import json
import os
import re
import ssl
import subprocess
import tempfile
import threading
import time
import urllib.request

import dav
from tablet import APP, Teacher, adb, check, end, hook, on_top, reset_done, say, school_key, set_up, shell, shot, state, until, windows

DRIVES = {"services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://10.0.2.2:8765/", "personal": True}]}]}
LOCALSEND = "org.localsend.localsend_app"
VERSION = 661  # 1.19.1 for x86_64: Guppy would take the one for ARM, and that dies on the emulator with Android 11
DEVICE = "r204-07"
folder = tempfile.mkdtemp()
subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-sha256", "-days", "7", "-subj", "/CN=test", "-keyout", folder + "/key", "-out", folder + "/cert"], stderr=subprocess.DEVNULL, check=True)
context = ssl.create_default_context()  # every device makes its own certificate, and LocalSend asks for one
context.check_hostname, context.verify_mode = False, ssl.CERT_NONE
context.load_cert_chain(folder + "/cert", folder + "/key")


def alias():
    adb("forward", "tcp:53318", "tcp:53317")
    try:
        with urllib.request.urlopen("https://127.0.0.1:53318/api/localsend/v2/info", timeout=4, context=context) as answer:
            return json.load(answer).get("alias")
    except (OSError, ValueError) as e:
        return f"no answer: {type(e).__name__}"


def answers(name, seconds=25):
    return until(lambda: alias() == name, seconds)


def log():
    return shell(f"logcat -d -v time -s Guppy:* | tail -25; logcat -d -b crash -v brief | grep -A12 {LOCALSEND} | tail -25")


def open_app():
    """As from the start screen. Returns whether the cover came, and for how many seconds it stood there."""
    shell(f"am start -n {LOCALSEND}/.MainActivity")
    began = time.monotonic()
    if not until(lambda: windows("preparing"), 6):
        return False, 0
    return True, round(time.monotonic() - began + covered(), 1)


def covered():
    began = time.monotonic()
    until(lambda: not windows("preparing"), 30)
    return time.monotonic() - began


def home():
    shell("input keyevent HOME")
    until(lambda: not on_top(LOCALSEND + "/"), 10)
    time.sleep(3)  # a session begins with the page for the sign-in, which comes after the start screen


def outcomes():
    return re.findall(r"the name in LocalSend: (\w+)", shell("logcat -d -v raw -s Guppy:*"))


def timing():
    """The steps of the last time, in ms."""
    return (re.findall(r"the name in LocalSend: (.*)", shell("logcat -d -v raw -s Guppy:*")) or [""])[-1].strip()


def reset():
    before = state().get("reset_time")
    hook("reset")
    return until(lambda: state().get("reset_time") != before and reset_done(), 120)


stood = []


def named(who, name):
    """Opens LocalSend, which has another name yet, and looks from outside."""
    before = len(outcomes())
    came, seconds = open_app()
    check(f"{who}: a cover while LocalSend gets ready", came, log())
    check(f"{who}: others see {name}", answers(name), (alias(), log()))
    print(f"note  {who}: the cover stood there for {seconds} s, {timing()}")
    check(f"{who}: the cover goes, and soon", not windows("preparing") and seconds < 20, (seconds, windows()))
    check(f"{who}: LocalSend is in front", on_top(LOCALSEND + "/"), shell("dumpsys activity activities | grep ResumedActivity"))
    stood.append(seconds)
    home()


dav.start()
key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
apk = os.path.join(folder, "localsend.apk")
subprocess.run(["curl", "-sfL", "--retry", "5", "--retry-all-errors", "-o", apk, f"https://f-droid.org/repo/{LOCALSEND}_{VERSION}.apk"], check=True)
answer = adb("install", "-r", apk)
if not check("LocalSend is there", "Success" in answer, answer):
    end()
set_up({
    "device.json": {"room": "r204", "number": "07"},
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
    "classroom.json": {"private_key": private},
    "netdrives.json": DRIVES,
}, os.environ["GUPPY_APK"])
until(reset_done, 120)
print("note  LocalSend", shell(f"dumpsys package {LOCALSEND} | grep versionName").strip())
check("the accessibility service runs", until(lambda: state().get("accessibility"), 30), state())

say("A guest")
named("a guest", DEVICE)
shot("localsend-home")
came, _ = open_app()
check("the second time LocalSend opens without a cover", not came and on_top(LOCALSEND + "/"), (came, shell("dumpsys activity activities | grep ResumedActivity"), log()))
check("and has the name still", answers(DEVICE), alias())
shot("localsend-guest")
home()

say("Somebody signs in")
answer = hook("sign_in", f"--es user {dav.USER} --es password {dav.PASSWORD}")
check("signed in", answer == "ok", answer)
named("signed in", f"{dav.USER} ({DEVICE})")

say("After a reset")
check("reset", reset(), state())
named("after the reset", DEVICE)

hook("sign_in", f"--es user {dav.USER} --es password {dav.PASSWORD}")
named("signed in after it", f"{dav.USER} ({DEVICE})")
check("reset", reset(), state())
named("after another reset", DEVICE)
print(f"note  the cover: {sorted(stood)[len(stood) // 2]} s in the middle of {len(stood)} times, {stood}")

say("Shared to LocalSend")
check("reset", reset(), state())
shell(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT Seepferdchen -n {LOCALSEND}/.MainActivity")
check("nothing is touched", until(lambda: outcomes()[-1:] == ["NOT_NOW"], 25), log())
check("the cover is gone", until(lambda: not windows("preparing"), 5), windows())
time.sleep(2)
found = shell("uiautomator dump /sdcard/ui.xml >/dev/null; cat /sdcard/ui.xml")
selected = [re.sub(r"&#10;.*", "", label) for label in re.findall(r'content-desc="([^"]*)"[^>]*selected="true"', found)]
check("what was shared is there", "Files: 1" in found or "Dateien: 1" in found, (selected, re.findall(r'content-desc="([^"]+)"', found)))
shot("localsend-shared")
home()

say("Somebody leaves in the middle")
check("reset", reset(), state())
shell(f"am start -n {LOCALSEND}/.MainActivity")
check("the cover is there", until(lambda: windows("preparing"), 10), log())
time.sleep(1)
shot("localsend-cover")
home()
check("it goes with LocalSend", until(lambda: not windows("preparing"), 4), windows())
shell(f"am start -n {LOCALSEND}/.MainActivity")
check("the next time the name arrives", answers(DEVICE, 40), (alias(), log()))
home()

say("With a teacher")
check("reset", reset(), state())
adb("forward", "tcp:47100", "tcp:47100")
teacher = Teacher(key, "r204-07")
check("connected", until(lambda: teacher.state, 30))
teacher.send(cmd="pictures", on=True)
check("the note is there", until(lambda: windows("note"), 20), windows())
shell(f"am start -n {LOCALSEND}/.MainActivity")
check("the cover is there", until(lambda: windows("preparing"), 10), windows())
for at in range(3):
    names = [name for name, _, _ in windows()]
    shot(f"localsend-note-{at}")
    print(f"note  above everything, topmost first: {names}")
    time.sleep(0.7)
check("the note stands above the cover", "preparing" in names and "note" in names and names.index("note") < names.index("preparing"), names)
teacher.send(cmd="localsend", on=True)
check("a block closes LocalSend and the cover", until(lambda: not on_top(LOCALSEND + "/") and not windows("preparing"), 15), (windows(), log()))
teacher.send(cmd="localsend", on=False)
teacher.send(cmd="pictures", on=False)

say("Without the accessibility service")
check("reset", reset(), state())
shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS")  # otherwise Guppy switches it on again
shell("settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0")
check("the service is off", until(lambda: not state().get("accessibility"), 20), state())
came, _ = open_app()
check("no cover", not came, windows())
until(lambda: not alias().startswith("no answer"), 40)
check("LocalSend keeps the name it has made up", not alias().startswith("no answer") and DEVICE not in alias(), alias())
end()
