#!/usr/bin/env python3
"""A trial, not for main: what ToonCraft shows, step by step."""
import os
import re
import time

from tablet import Picture, check, end, nodes, on_top, reset_done, said, set_up, shell, shot, state, until

TOON = "io.github.artcraftandroid.tooncraft"
set_up({"device.json": {"room": "Bio", "number": "07"}, "admin.json": {"password": "e2e-password"},
        "android.json": {"remove": ["browser", "documents", "notes", "camera", "gallery", "calculator", "clock", "calendar", "music", "localsend", "music-studio"]}}, os.environ["GUPPY_APK"], standard=True)
until(reset_done, 180)
before = state().get("reset_time")
if not check("ToonCraft is there", until(lambda: TOON in shell("pm list packages --user 0"), 900), shell("logcat -d -s Guppy:* | tail -20")):
    end()
until(lambda: state().get("reset_time") != before and reset_done(), 240)
shell(f"cmd locale set-app-locales {TOON} --user 0 --locales de-DE")
shell(f"monkey -p {TOON} -c android.intent.category.LAUNCHER 1")
until(lambda: on_top(TOON), 40)
time.sleep(12)


def show(name):
    shot(f"app-toon-{name}")
    print(f"STEP {name}: {shell('dumpsys activity activities | grep -m1 ResumedActivity').strip()}", flush=True)
    for it in nodes():
        if it.words or it.clickable:
            print("   ", sorted(it.words), (it.left, it.top, it.right, it.bottom), "click" if it.clickable else "", flush=True)


show("1-open")
import math
W, H = Picture().width, Picture().height
shell("input tap 2510 50")
time.sleep(6)
shell("input tap 1390 1354")  # Create
time.sleep(10)
shell("input tap 755 1250")  # Skip
time.sleep(4)
show("2-canvas")


def line(points, wait=2):
    """One stroke of a finger."""
    steps = [f"input motionevent DOWN {points[0][0]} {points[0][1]}"] + [f"input motionevent MOVE {x} {y}" for x, y in points[1:]] + [f"input motionevent UP {points[-1][0]} {points[-1][1]}"]
    shell("; ".join(steps))
    time.sleep(wait)


X, Y = 1280, 800
body = [(int(X + 420 * math.cos(a / 32 * math.tau)), int(Y + 230 * math.sin(a / 32 * math.tau))) for a in range(33)]
if os.environ["TURN"] == "1":
    shell("input tap 2510 150")
    time.sleep(3)
    show("3-colour")
    shell("input tap 2510 150")
    time.sleep(2)
    shell("input tap 50 350")  # the brush once more
    time.sleep(3)
    show("4-brushes")
    shell("input tap 1280 800")
    time.sleep(2)
    shell("input tap 50 650")
    time.sleep(3)
    show("5-tool-6")
    line(body)
    show("6-with-tool-6")
else:
    line(body)
    show("3-body")
    line([(2510, 150), (2300, 300), (1900, 500), (1500, 700), (X, Y)])
    show("4-dropped")
    line([(X - 420, Y), (X - 640, Y - 190), (X - 580, Y), (X - 640, Y + 190), (X - 420, Y)])
    show("5-tail")
    shell("input tap 2510 1550")
    time.sleep(3)
    show("6-timeline")
    shell("input tap 453 50")
    time.sleep(3)
    show("7-actions")
end()
