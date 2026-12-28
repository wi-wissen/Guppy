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
bad = 0
for turn in range(24):
    busy = turn % 2
    load = [subprocess.Popen(["adb", "shell", "timeout 40 sh -c 'while :; do :; done'"]) for _ in range(12 if busy else 0)]
    shell("logcat -c; input keyevent HOME")
    out, back = hook("sign_out"), hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
    good = opened(25)
    print(f"turn {turn} busy {busy}: out {out} in {back} -> {'ok' if good else 'NOT'}", flush=True)
    if not good:
        bad += 1
        print("   ", said(), flush=True)
        print(shell("logcat -d -v time | grep -iE 'documentsui|DocumentsProvider|DocumentsContract|ProvidersCache|RootsCache|DirectoryLoader|FileNotFound|unknown document' | grep -v 'Displayed\\|AccessibilityNode' | cut -c1-260 | tail -40"), flush=True)
        print(shell("content query --uri content://io.github.wi_wissen.goldfish.files/root"), flush=True)
        shell("input keyevent HOME")
        print("    once more:", bool(opened(20)), flush=True)
    for it in load:
        it.kill()
    shell("pkill -f 'while :'")
check("always with the files of the person", bad == 0, f"{bad} of 24 failed")
end()
