#!/usr/bin/env python3
"""A trial, not for main: the same without Guppy. Is it Android itself?"""
import re
import time

from tablet import Picture, adb, root, said, shell, until

adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
root()
time.sleep(10)
W, H = Picture().width, Picture().height
print(shell("pm create-user Weber"))
user = max(int(n) for n in re.findall(r"UserInfo\{(\d+):", shell("pm list users")))
print(shell(f"am start-user -w {user}; locksettings set-password --user {user} geheim12; am stop-user -w -f {user}"))


def dots():
    return max((w.count("\u2022") for w in said()), default=0)


for at in range(10):
    for way in ("", "input keyevent HOME; sleep 2"):
        shell(way) if way else None
        shell(f"am switch-user {user}; sleep 7; input swipe {W // 2} {H * 9 // 10} {W // 2} {H // 5} 150; sleep 3; input text geheim12; sleep 2")
        seen = dots()
        print(f"RESULT {'good' if seen == 8 else 'BAD '} {seen} without Guppy, {at} {way}", flush=True)
        if at == 5 and seen == 8:
            shell("input keyevent ENTER; sleep 8")
        shell(f"am switch-user 0; sleep 3; am stop-user -w -f {user}; sleep 3")
