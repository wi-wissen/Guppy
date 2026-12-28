#!/usr/bin/env python3
"""A trial, not for main: what ProCraft and CapCraft show, step by step."""
import os
import time

from tablet import check, hook, end, nodes, on_top, reset_done, said, set_up, shell, shot, standard_without, state, until

APPS = {"procraft": "io.github.artcraftandroid.procraft", "capcraft": "io.github.artcraftandroid.capcraft"}
set_up({"device.json": {"room": "Bio", "number": "07"}, "admin.json": {"password": "e2e-password"},
        "android.json": {"remove": standard_without("painting" if os.environ["TURN"] == "1" else "painting")}}, os.environ["GUPPY_APK"], standard=True)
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
shell(f"cmd locale set-app-locales {package} --user 0 --locales de-DE; monkey -p {package} -c android.intent.category.LAUNCHER 1")
time.sleep(15)
touch(2476, 65, 5)
touch(2050, 320, 15)
show("q1-canvas")
shell("input swipe 900 800 1600 700 600")
time.sleep(3)
show("q2-line")
icons = sorted({(it.x, it.y) for it in nodes() if it.clickable and it.top < 150 and it.right - it.left < 400})
print("ICONS", icons, flush=True)
# Without names: where the app it resembles has its five tools, from the right.
places = icons or [(x, 50) for x in (2500, 2400, 2300, 2200, 2100, 60, 160, 260, 360, 460)]
for at, (x, y) in enumerate(places[-12:]):
    touch(x, y, 3)
    show(f"q3-{at:02}-{x}")
    if not icons:
        touch(x, y, 2)
    else:
        shell("input tap 1280 1500")
        time.sleep(2)
show("q4-end")
end()
