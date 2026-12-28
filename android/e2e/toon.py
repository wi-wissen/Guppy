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
W, H = Picture().width, Picture().height
if os.environ["TURN"] == "2":  # the example
    shell("input tap 350 520")
    time.sleep(15)
    show("2-example")
    shell(f"input tap {W // 2} {H // 2}")
    time.sleep(3)
    show("3-touched")
    end()
shell("input tap 2510 50")
time.sleep(6)
show("2-plus")
found = [it for it in nodes() for word in it.words if re.search(r"(?i)^(create|ok|done|start|new project|blank|empty|project|1920|1080)", word)]
print("FOUND", [sorted(it.words) for it in found], flush=True)
if found:
    best = next((it for it in found if any(word.lower().startswith(("create", "ok", "done")) for word in it.words)), found[0])
    shell(f"input tap {best.x} {best.y}")
    time.sleep(10)
    show("3-created")


def line(points, ms=900):
    """One stroke of a finger."""
    steps = [f"input motionevent DOWN {points[0][0]} {points[0][1]}"] + [f"input motionevent MOVE {x} {y}" for x, y in points[1:]] + [f"input motionevent UP {points[-1][0]} {points[-1][1]}"]
    shell("; ".join(steps))


import math
X, Y = W // 2, H // 2
line([(int(X + 360 * math.cos(a / 24 * math.tau)), int(Y + 200 * math.sin(a / 24 * math.tau))) for a in range(25)])
time.sleep(2)
show("4-body")
line([(X - 350, Y), (X - 560, Y - 170), (X - 500, Y), (X - 560, Y + 170), (X - 350, Y)])
time.sleep(2)
show("5-tail")
end()
