#!/usr/bin/env python3
"""A trial, not for main: is an order lost that comes right after the password of an account?"""
import os
import re
import time

from tablet import APP, Picture, reset_done, said, set_up, shell, until

set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "android.json": {"apps": []}}, os.environ["GUPPY_APK"])
until(reset_done, 120)
time.sleep(5)
W, H = Picture().width, Picture().height


def raw(user, command, extras=""):
    return shell(f"am broadcast --user {user} -n {APP}/.E2eReceiver --es do {command} {extras}")


def current():
    return int(shell("am get-current-user").strip() or -1)


def locked():
    return bool(re.search(r"(mShowingLockscreen|isKeyguardShowing|mIsShowing|showing)=true", shell("dumpsys window | grep -iE 'keyguard|showing'")))


print("add", raw(0, "account_add", "--es name Weber --es password geheim12")[-60:])
user = max(int(n) for n in re.findall(r"UserInfo\{(\d+):", shell("pm list users")))
lost = 0
for at in range(14):
    until(lambda: "running" not in next(line for line in shell("pm list users").splitlines() if f"{{{user}:" in line), 40)
    raw(0, "account_enter", "--es name Weber")
    until(lambda: current() == user and locked(), 40)
    shell(f"sleep 4; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150; sleep 3; input text geheim12; sleep 2")
    seen = max((w.count("\u2022") for w in said()), default=0)
    shell("logcat -c; input keyevent ENTER")
    until(lambda: not locked(), 15)
    if at % 2:
        until(lambda: '"here\\":true' in raw(user, "accounts") or '"here":true' in raw(user, "accounts"), 60)
    state = shell(f"dumpsys user | grep -A12 'UserInfo.{user}:' | grep -i 'state'").strip()
    answer = " ".join(raw(user, "account_leave").split())
    gone = until(lambda: current() == 0, 25)
    lost += not gone
    print(f"RESULT {'after an answer' if at % 2 else 'at once'}: dots {seen}, {'left' if gone else 'STILL THERE'}; {state}; {answer[-160:]}", flush=True)
    print(shell("logcat -d -v time | grep -E 'E2eReceiver|not signed out|Unable to launch|Start proc.*goldfish|BroadcastQueue|USER_UNLOCK|logout|unlockUser|UserController' | cut -c1-230 | head -30"), flush=True)
    if not gone:
        print("again:", " ".join(raw(user, "account_leave").split())[-120:], until(lambda: current() == 0, 25), flush=True)
print(f"RESULT {lost} of 14 lost")
