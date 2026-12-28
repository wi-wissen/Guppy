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
tried = set()
for step in range(2, 8):
    found = next((it for it in nodes() for word in it.words if word not in tried and re.search(r"(?i)^(new|create|start|skip|ok|got it|continue|next|allow|neu|erstell|leer|los|weiter|überspringen|verstanden|projekt)|new (project|animation)|neues", word)), None)
    if not found:
        break
    tried |= found.words
    print("TAP", sorted(found.words), flush=True)
    shell(f"input tap {found.x} {found.y}")
    time.sleep(5)
    show(f"{step}-tapped")
W, H = Picture().width, Picture().height
shell(f"input swipe {W * 4 // 10} {H // 2} {W * 6 // 10} {H * 4 // 10} 600")
time.sleep(3)
show("9-drawn")
end()
