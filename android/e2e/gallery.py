#!/usr/bin/env python3
"""A trial, not for main: what Fossify's gallery asks, before and after a reset, and where "All files" leads."""
import os
import sys
import time

from tablet import adb, check, end, find, hook, on_top, reset_done, said, set_up, shell, shot, state, until

GALLERY = "org.fossify.gallery"
GIVEN = os.environ.get("TURN") != "2"  # 2: as before, without the right
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"},
        "android.json": {"remove": ["browser", "localsend", "documents", "notes", "camera", "calculator", "clock", "calendar", "music"]}}, os.environ["GUPPY_APK"], standard=True)
until(reset_done, 180)
before = state().get("reset_time")
if not check("the gallery is there", until(lambda: GALLERY in shell("pm list packages --user 0"), 600), shell("logcat -d -s Guppy:* | tail -20")):
    end()
until(lambda: state().get("reset_time") != before and reset_done(), 240)


def front():
    return shell("dumpsys activity activities | grep -m1 ResumedActivity").strip()


def look(when):
    if not GIVEN:
        shell(f"appops set {GALLERY} MANAGE_MEDIA default")
    print(f"RESULT {when}: ops", " ".join(shell(f"appops get {GALLERY} | grep -E 'MANAGE'").split()), flush=True)
    shell(f"am force-stop {GALLERY}; monkey -p {GALLERY} -c android.intent.category.LAUNCHER 1")
    until(lambda: on_top(GALLERY), 40)
    time.sleep(6)
    asks = find("All files")
    print(f"RESULT {when}: {'ASKS' if asks else 'no question'}: {said()}", flush=True)
    shot(f"gallery-{when}")
    return asks


def reset():
    time.sleep(1)
    hook("reset")
    time.sleep(3)
    until(reset_done, 120)
    time.sleep(3)


shell("mkdir -p /sdcard/Pictures/x; screencap -p /sdcard/Pictures/x/a.png; content call --uri content://media --method scan_volume --arg external_primary")
asks = look("first")
if asks:
    shell(f"input tap {asks.x} {asks.y}")
    for at in range(6):
        time.sleep(1.5)
        print(f"RESULT All files, {at}: {front()} {said()}", flush=True)
    shot("gallery-all-files")
    shell("input keyevent HOME")
    asks = look("again")
    if asks:
        media = find("Media only")
        shell(f"input tap {media.x} {media.y}") if media else None
        time.sleep(3)
        print(f"RESULT Media only: {front()} {said()}", flush=True)
    look("after the answer")
reset()
look("after a reset")
end()
