#!/usr/bin/env python3
"""A trial, not for main: under which circumstances does Android's password page of another user take keys?"""
import os
import re
import time

from tablet import APP, Picture, reset_done, said, set_up, shell, until

set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "android.json": {"apps": []}}, os.environ["GUPPY_APK"])
until(reset_done, 120)
W, H = Picture().width, Picture().height


def ask(command, extras="", user=0):
    found = re.search(r'data="(.*)"', shell(f"am broadcast --user {user} -n {APP}/.E2eReceiver --es do {command} {extras}"), re.S)
    return found and found.group(1)


def dots():
    return max((w.count("\u2022") for w in said()), default=0)


def ime():
    text = shell("dumpsys input_method")
    keep = [re.search(p, text) for p in (r"mCurClient=\S+", r"mHaveConnection=\w+", r"mCurFocusedWindow=.*uid=\d+ pid=\d+", r"mCurrentUserId=\d+", r"mCurMethodId=\S+")]
    lasting = shell("dumpsys window windows | grep -A12 'Window #.*NotificationShade' | grep -E 'mAttrs|fl=' ; dumpsys window windows | grep -cE 'InputMethod}'")
    return " ".join(k.group(0) for k in keep if k)[:400] + " | " + re.sub(r"\s+", " ", lasting)[:500] + " | pid systemui " + shell("pidof com.android.systemui").strip()


def back():
    shell(f"am switch-user 0; sleep 3; am stop-user -w -f {user}; sleep 3")


own = None


def enter(name, before=lambda: None, unlock=False, wait=6):
    before()
    shell("logcat -c")
    own() if own else ask("account_enter", "--es name Weber")
    time.sleep(wait)
    first = ime()
    shell(f"input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150")
    time.sleep(3)
    shell("input text geheim12")
    time.sleep(2)
    seen = dots()
    print(f"RESULT {'good' if seen == 8 else 'BAD '} {seen} {name}\n    at first {first}\n    then     {ime()}", flush=True)
    if seen != 8:
        pass
    if unlock and dots() == 8:
        shell("input keyevent ENTER; sleep 8")
    back()


def hook(command, value):
    shell(f"am broadcast --user 0 -n {APP}/.E2eUsersReceiver --es do {command} --es value {value}")


def reset():
    ask("reset")
    time.sleep(2)
    until(reset_done, 120)
    time.sleep(3)


print("add", ask("account_add", "--es name Weber --es password geheim12"))
user = max(int(n) for n in re.findall(r"UserInfo\{(\d+):", shell("pm list users")))
SERVICE = f"{APP}/{APP}.capture.GuppyAccessibilityService"


def service(on):
    shell(f"settings put secure enabled_accessibility_services '{SERVICE if on else ''}'; sleep 3")


def listener(on):
    shell(f"cmd notification {'allow' if on else 'disallow'}_listener {APP}/.notices.NoticeListener; sleep 2")


def by_shell():
    shell(f"am switch-user {user}")


def settings_in_front():
    ask("admin")
    shell("am start --user 0 -a android.settings.SETTINGS; sleep 3")


def shut_up():
    """No activity of Guppy at home is there any more."""
    shell(f"am start --user 0 -n com.android.chrome/com.google.android.apps.chrome.Main; sleep 4; am stack list | grep -B3 HomeActivity | head -4")


ways = [
    ("as it is", lambda: None, lambda: None),
    ("without the accessibility service", lambda: service(False), lambda: service(True)),
    ("without the listener", lambda: listener(False), lambda: listener(True)),
    ("another page in front", settings_in_front, lambda: None),
    ("Chrome in front", shut_up, lambda: None),
    ("Android switches, not Guppy", lambda: globals().update(own=by_shell), lambda: globals().update(own=None)),
]
own = None
if os.environ.get("TURN") == "2":
    ways.reverse()
print(shell("dumpsys window windows | grep -E 'Window #|mAttrs|isOnScreen' | grep -A2 wi_wissen | cut -c1-300"))
enter("first")
for turn in range(3):
    for name, before, after in ways:
        enter(name, before)
        after()
