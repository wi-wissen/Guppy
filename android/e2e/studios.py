#!/usr/bin/env python3
"""A trial, not for main: what ProCraft and CapCraft show, step by step."""
import os
import time

from tablet import check, hook, end, nodes, on_top, reset_done, said, set_up, shell, shot, standard_without, state, until

APPS = {"procraft": "io.github.artcraftandroid.procraft", "capcraft": "io.github.artcraftandroid.capcraft"}
set_up({"device.json": {"room": "Bio", "number": "07"}, "admin.json": {"password": "e2e-password"},
        "android.json": {"remove": standard_without("painting", "video-studio")}}, os.environ["GUPPY_APK"], standard=True)
until(reset_done, 180)
before = state().get("reset_time")
check("it is there", until(lambda: APPS["procraft" if os.environ["TURN"] == "1" else "capcraft"] in shell("pm list packages --user 0"), 1500), shell("logcat -d -s Guppy:* | tail -20"))
until(lambda: state().get("reset_time") != before and reset_done(), 120)
front = lambda: shell("dumpsys activity activities | grep -m1 ResumedActivity").strip().splitlines()[0]


def show(name):
    shot(f"app-toon-{name}")
    print(f"STEP {name}: {front()}", flush=True)
    for it in nodes():
        if it.words or it.clickable:
            print("   ", sorted(it.words), (it.left, it.top, it.right, it.bottom), "click" if it.clickable else "", flush=True)


def place(*words, near=None):
    return next((it for it in nodes() if any(w in word for w in words for word in it.words)), None)


def touch(x, y, wait=2):
    shell(f"input tap {x} {y}")
    time.sleep(wait)


package = APPS["procraft"]
until(lambda: APPS["capcraft"] in shell("pm list packages --user 0"), 600)
for it in APPS.values():
    print("VERSION", it, shell(f"dumpsys package {it} | grep -m3 'versionName\\|versionCode\\|primaryCpuAbi'").split(), flush=True)
shell(f"cmd locale set-app-locales {package} --user 0 --locales de-DE; monkey -p {package} -c android.intent.category.LAUNCHER 1")
time.sleep(15)
touch(2476, 65, 5)
touch(2050, 320, 15)
COLOUR = (2434, 43)
shell("input swipe 50 577 50 420 800")
time.sleep(2)
import math
loop = [(round(1280 + 400 * math.cos(at / 20 * math.tau)), round(800 + 240 * math.sin(at / 20 * math.tau))) for at in range(21)]
shell("; ".join(f"input swipe {a[0]} {a[1]} {b[0]} {b[1]} 250" for a, b in zip(loop, loop[1:])))
show("r1-loop")
touch(*COLOUR, 3)
show("r2-colour")
for tab in ("Klassisch", "Classic", "Harmonie", "Wert", "Werte", "Value", "Paletten", "Palettes"):
    it = place(tab)
    if it:
        touch(it.x, it.y, 3)
        show(f"r3-{tab.lower()}")
touch(*COLOUR, 3)
show("r4-closed")
shell(f"input swipe {COLOUR[0]} {COLOUR[1]} 1280 800 1500")
time.sleep(4)
show("r5-drop-swipe")
shell("input tap 50 1250")
time.sleep(3)
shell(f"input draganddrop {COLOUR[0]} {COLOUR[1]} 1280 800 2000")
time.sleep(4)
show("r6-drop-hold")
touch(1876, 44, 3)
show("r7-brushes")
touch(1876, 44, 3)
show("r8-brushes-again")
end()
