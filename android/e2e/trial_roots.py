#!/usr/bin/env python3
"""Trial, not for main: signs out and in, and opens the drive in Android's file app at once, on a tablet that is busy."""
import os, subprocess, sys, time, random
import dav, tablet
from dav import PASSWORD, ROOT, USER
from tablet import adb, check, end, find, hook, on_top, reset_done, said, set_up, shell, state, until
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"},
        "netdrives.json": {"services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://10.0.2.2:8765/", "personal": True}]}]}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
(ROOT / "Aufsatz.txt").write_text("x\n"); (ROOT / "Physik").mkdir(); (ROOT / "Physik/Bild.bin").write_bytes(b"x" * 5000)
dav.start()
print("sign in", hook("sign_in", f"--es user {USER} --es password {PASSWORD}"), flush=True)


def opened(seconds):
    shell("am start -n io.github.wi_wissen.goldfish/.FilesActivity")
    tablet.sees("E2E", seconds=20)
    tablet.tap("E2E")
    return until(lambda: find("Aufsatz.txt"), seconds)


print("the first time", opened(30), flush=True)
bad = tried = 0
SIGN = f"--es user {USER} --es password {PASSWORD}"
# (what, seconds in the background before the sign-in, reset between, busy)
WAYS = [("again at once", 0, False, 0), ("again after 20 s in the background", 20, False, 0), ("again, busy", 5, False, 6), ("after a reset", 0, True, 0)]
for turn in range(16):
    what, rest, reset, busy = WAYS[turn % 4]
    shell("input keyevent HOME")
    time.sleep(rest)
    shell("logcat -c")
    load = [subprocess.Popen(["adb", "shell", "timeout 30 sh -c 'while :; do :; done'"]) for _ in range(busy)]
    if reset:
        hook("sign_out")
        time.sleep(3)
        until(reset_done, 120)
    answer = hook("sign_in", SIGN)
    if answer != "ok":
        print(f"turn {turn} {what}: no sign-in, {answer}", flush=True)
        continue
    tried += 1
    good = opened(20)
    print(f"turn {turn} {what} -> {'ok' if good else 'NOT'}", flush=True)
    if not good:
        bad += 1
        print("   ", said(), flush=True)
        print(shell("logcat -d -v time | grep -iE 'documentsui|DocumentsContract|ProvidersCache|DirectoryLoader|FileNotFound|unknown document' | grep -v 'Displayed\\|AccessibilityNode\\|ActivityTaskManager' | cut -c1-240 | tail -25"), flush=True)
        print("    once more:", bool(opened(20)), flush=True)
    for it in load:
        it.wait()
check("always with the files of the person", bad == 0 and tried == 16, f"{bad} of {tried} failed")
end()
