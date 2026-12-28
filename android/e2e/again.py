#!/usr/bin/env python3
"""A trial, not for main: a finished tablet, the account opened by Guppy again and again."""
import os
import re
import time

from tablet import APP, Picture, reset_done, said, set_up, shell, until

set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "android.json": {"apps": []}}, os.environ["GUPPY_APK"])
until(reset_done, 120)
time.sleep(5)
W, H = Picture().width, Picture().height


def ask(command, extras=""):
    found = re.search(r'data="(.*)"', shell(f"am broadcast --user 0 -n {APP}/.E2eReceiver --es do {command} {extras}"), re.S)
    return found and found.group(1)


print("add", ask("account_add", "--es name Weber --es password geheim12"))
user = max(int(n) for n in re.findall(r"UserInfo\{(\d+):", shell("pm list users")))
good = 0
for at in range(12):
    if at % 2:
        ask("reset")
        time.sleep(2)
        until(reset_done, 120)
    until(lambda: '\\"accessibility\\":true' in (ask("state") or "") or '"accessibility":true' in (ask("state") or ""), 30)
    print("enter", ask("account_enter", "--es name Weber"))
    shell(f"sleep 7; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150; sleep 3; input text geheim12; sleep 2")
    seen = max((w.count("\u2022") for w in said()), default=0)
    good += seen == 8
    print(f"RESULT {'good' if seen == 8 else 'BAD '} {seen} {'after a reset' if at % 2 else ''} service again: ", end="")
    if at % 3 == 2:
        shell("input keyevent ENTER; sleep 8")
    shell(f"am switch-user 0; sleep 3; am stop-user -w -f {user}; sleep 5")
    print(re.findall(r'accessibility\\*":(\w+)', ask("state") or ""), flush=True)
print(f"RESULT {good} of 12")
