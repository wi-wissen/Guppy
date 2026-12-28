#!/usr/bin/env python3
"""A trial, not for main: from a tablet on which it works, one setting after the other. Which one breaks the password page?"""
import os
import re
import time

from tablet import APP, Picture, adb, root, said, shell, until

adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
root()
print(adb("install", "-r", os.environ["GUPPY_APK"]), shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver"))
shell(f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS; cmd appops set {APP} MANAGE_EXTERNAL_STORAGE allow; cmd appops set {APP} PROJECT_MEDIA allow")
time.sleep(5)
W, H = Picture().width, Picture().height


def ask(command, extras="", receiver="E2eReceiver"):
    found = re.search(r'data="(.*)"', shell(f"am broadcast --user 0 -n {APP}/.{receiver} --es do {command} {extras}"), re.S)
    return found and found.group(1)


print("add", ask("account_add", "--es name Weber --es password geheim12"))
user = max(int(n) for n in re.findall(r"UserInfo\{(\d+):", shell("pm list users")))


def enter(name):
    out = []
    for _ in range(3):
        shell(f"am switch-user {user}; sleep 7; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150; sleep 3; input text geheim12; sleep 2")
        out.append(max((w.count("\u2022") for w in said()), default=0))
        shell(f"am switch-user 0; sleep 3; am stop-user -w -f {user}; sleep 3")
    print(f"RESULT {'good' if out == [8, 8, 8] else 'BAD '} {out} + {name}", flush=True)


SERVICE = f"{APP}/{APP}.capture.GuppyAccessibilityService"
steps = {name: (lambda name=name: ask("step", f"--es value {name}", "E2eUsersReceiver")) for name in ("keyguard", "bar", "home", "locktask", "rules", "night", "token")}
steps["service"] = lambda: shell(f"settings put secure enabled_accessibility_services {SERVICE}; settings put secure accessibility_enabled 1")
steps["screen off once"] = lambda: shell("input keyevent SLEEP; sleep 3; input keyevent WAKEUP; sleep 3")
order = ["keyguard", "screen off once", "bar", "home", "locktask", "rules", "night", "token", "service"]
if os.environ["TURN"] == "2":
    order = ["service", "token", "night", "rules", "locktask", "home", "bar", "keyguard", "screen off once"]
enter("nothing")
for name in order:
    print("step", name, steps[name]())
    shell("input keyevent HOME; sleep 3")
    enter(name)
