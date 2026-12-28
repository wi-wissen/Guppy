#!/usr/bin/env python3
"""A trial, not for main: does Android's password page of another user take keys?"""
import os
import re
import time

from tablet import APP, Picture, reset_done, said, set_up, shell, shot, until

set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "android.json": {"apps": []}}, os.environ["GUPPY_APK"])
until(reset_done, 120)
W, H = Picture().width, Picture().height


def ask(command, extras=""):
    found = re.search(r'data="(.*)"', shell(f"am broadcast --user 0 -n {APP}/.E2eReceiver --es do {command} {extras}"), re.S)
    return found and found.group(1)


def dots():
    return max((w.count("\u2022") for w in said()), default=0)


def about(what):
    print(f"-- {what}")
    print(shell("dumpsys window displays | grep -E 'mCurrentFocus|mFocusedApp|mInputMethodTarget|imeInput|mFocusedWindow' | sort -u | head -8; "
                "dumpsys input | grep -E 'FocusedApplications|FocusedWindow|FocusedDisplayId|DispatchEnabled|DispatchFrozen|InputDispatcher.*(drop|anr)|PendingEvent|Interactive' -A1 | head -24; "
                "dumpsys input_method | grep -E 'mCurMethodId|mCurClient|mCurFocusedWindow|mShowRequested|mInputShown|mBoundToMethod|mCurUserActionNotificationSequenceNumber|mSettings|mCurrentUserId|mSystemReady|mHaveConnection|mCurId|mLastSwitchUserId|mCurToken' | head -24; "
                "logcat -d -v time | grep -iE 'InputDispatcher|InputMethodManager|LatinIME|Keyguard|not sending|Dropping' | tail -25"), flush=True)


print("add", ask("account_add", "--es name Weber --es password geheim12"))
bad = 0
for at in range(8):
    shell("logcat -c")
    print(f"\n== round {at + 1}: enter", ask("account_enter", "--es name Weber"), flush=True)
    time.sleep(6)
    shell(f"input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150")
    time.sleep(3)
    shell("input text geheim12")
    time.sleep(2)
    seen = dots()
    print("dots", seen)
    if seen != 8:
        bad += 1
        shot(f"keys-{at}-bad")
        about("bad")
        for name, way in (("touch the field", f"input tap {W // 2} {H * 58 // 100}"), ("on-screen keyboard", "settings put --user 11 secure show_ime_with_hard_keyboard 1"),
                          ("back and again", f"input keyevent BACK; sleep 2; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150"),
                          ("screen off and on", f"input keyevent SLEEP; sleep 3; input keyevent WAKEUP; sleep 2; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150")):
            shell(way)
            time.sleep(3)
            shell("input text geheim12")
            time.sleep(2)
            print(f"after {name}: dots", dots(), flush=True)
            shot(f"keys-{at}-{name.replace(' ', '-')}")
            if dots():
                break
        about("afterwards")
    else:
        about("good")
        if at % 2:
            shell("input keyevent ENTER; sleep 6")
            print("in front", shell("dumpsys activity activities | grep ResumedActivity | head -1"))
    shell("am switch-user 0; sleep 3; am stop-user -w -f 11; sleep 3")
print(f"{bad} of 8 bad")
