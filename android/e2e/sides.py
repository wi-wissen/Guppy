#!/usr/bin/env python3
"""A trial, not for main: is it the shared account or the way the other one was made? TURN=1: a finished tablet, 2: Guppy is only device owner."""
import os
import re
import time

from tablet import APP, Picture, adb, reset_done, root, said, set_up, shell, until

if os.environ["TURN"] == "1":
    set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "android.json": {"apps": []}}, os.environ["GUPPY_APK"])
    until(reset_done, 120)
else:
    adb("wait-for-device")
    until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
    root()
    print(adb("install", "-r", os.environ["GUPPY_APK"]), shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver"))
time.sleep(5)
W, H = Picture().width, Picture().height


def ask(command, extras="", receiver="E2eReceiver"):
    found = re.search(r'data="(.*)"', shell(f"am broadcast --user 0 -n {APP}/.{receiver} --es do {command} {extras}"), re.S)
    return found and found.group(1)


def newest():
    return max(int(n) for n in re.findall(r"UserInfo\{(\d+):", shell("pm list users")))


print("by Guppy", ask("account_add", "--es name Weber --es password geheim12"))
weber = newest()
print("allowed", ask("allow_users", receiver="E2eUsersReceiver"), shell("pm create-user Plain"))
plain = newest()
print(shell(f"am start-user -w {plain}; locksettings set-password --user {plain} geheim12; am stop-user -w -f {plain}; pm list users"))
for turn in range(6):
    for name, user in (("made by Android", plain), ("made by Guppy", weber)):
        shell("logcat -c")
        shell(f"am switch-user {user}; sleep 7; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150; sleep 3; input text geheim12; sleep 2")
        seen = max((w.count("\u2022") for w in said()), default=0)
        print(f"RESULT {'good' if seen == 8 else 'BAD '} {seen} {name}", flush=True)
        if turn < 2:
            print(shell("logcat -d -v time | grep -E 'Orientation|frozen|WIN DEATH|Skipped|ocus|Keyguard.*(show|reset|bouncer)|START u|Displayed' | grep -v 'Dropping\|Cancelling' | cut -c1-230 | head -60"))
        shell(f"am switch-user 0; sleep 3; am stop-user -w -f {user}; sleep 3")
