#!/usr/bin/env python3
"""A trial, not for main: when does the accessibility service of the shared account break the password page? Measured without uiautomator."""
import os
import re
import time

from tablet import APP, Picture, adb, root, said, shell, until

adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
root()
print(adb("install", "-r", os.environ["GUPPY_APK"]), shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver"))
shell(f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS")
time.sleep(5)
W, H = Picture().width, Picture().height
SERVICE = f"{APP}/{APP}.capture.GuppyAccessibilityService"


def ask(command, extras=""):
    found = re.search(r'data="(.*)"', shell(f"am broadcast --user 0 -n {APP}/.E2eReceiver --es do {command} {extras}"), re.S)
    return found and found.group(1)


print("add", ask("account_add", "--es name Weber --es password geheim12"))
user = max(int(n) for n in re.findall(r"UserInfo\{(\d+):", shell("pm list users")))


def service(on, wait=2):
    shell(f"settings put secure enabled_accessibility_services '{SERVICE if on else ''}'; settings put secure accessibility_enabled {int(on)}; sleep {wait}")


def enter(name, before=lambda: None, after=lambda: None, times=4):
    out = ""
    for _ in range(times):
        before()
        shell(f"logcat -c; am switch-user {user}; sleep 7; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150; sleep 3; input text geheim12; sleep 1")
        out += "x" if "due to no window focus" in shell("logcat -d") else "o"
        shell(f"input keyevent BACK; am switch-user 0; sleep 4; am stop-user -w -f {user}; sleep 3")
        after()
    print(f"RESULT {out} {name}", flush=True)


def dumped():
    enter("on, while uiautomator reads in between", after=lambda: said())


def off():
    service(False)
    enter("off for good")
    service(True)


plan = [
    lambda: enter("on"),
    lambda: enter("off just before, 1 s", lambda: service(False, 1), lambda: service(True, 3)),
    off,
    lambda: enter("off just before, 0 s", lambda: service(False, 0), lambda: service(True, 3)),
    dumped,
    lambda: enter("on"),
    lambda: enter("off just before, 5 s", lambda: service(False, 5), lambda: service(True, 3)),
    lambda: enter("on"),
]
enter("never on")
service(True, 5)
print("runs", re.findall(r'accessibility\\*":(\w+)', ask("state") or ""))
if os.environ["TURN"] == "2":
    plan.reverse()
for it in plan:
    it()
