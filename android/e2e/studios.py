#!/usr/bin/env python3
"""A trial, not for main: what ProCraft and CapCraft show, step by step."""
import os
import time

from tablet import check, hook, end, nodes, on_top, reset_done, said, set_up, shell, shot, standard_without, state, until

APPS = {"procraft": "io.github.artcraftandroid.procraft", "capcraft": "io.github.artcraftandroid.capcraft"}
set_up({"device.json": {"room": "Bio", "number": "07"}, "admin.json": {"password": "e2e-password"},
        "android.json": {"remove": standard_without("painting" if os.environ["TURN"] == "1" else "video-studio")}}, os.environ["GUPPY_APK"], standard=True)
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


if os.environ["TURN"] == "1":  # ProCraft: a canvas and its tools
    package = APPS["procraft"]
    shell(f"cmd locale set-app-locales {package} --user 0 --locales de-DE; monkey -p {package} -c android.intent.category.LAUNCHER 1")
    time.sleep(15)
    touch(2476, 65, 5)
    show("p1-plus")
    listed = [it for it in nodes() for w in it.words if __import__("re").search(r"(?i)bildschirm|screen|square|quadrat|px|2048|leinwand|canvas|a4|create|erstellen", w)]
    print("FOUND", [sorted(it.words) for it in listed], flush=True)
    if listed:
        touch(listed[0].x, listed[0].y, 10)
    show("p2-canvas")
    made = place("Erstellen", "Create", "Fertig")
    if made:
        touch(made.x, made.y, 10)
        show("p3-made")
    done = place("Skip", "Überspringen", "Weiter", "OK", "Los", "Verstanden")
    if done:
        touch(done.x, done.y, 5)
        show("p4-skipped")
    shell("input swipe 900 800 1600 700 600")
    time.sleep(3)
    show("p5-line")
    icons = [it for it in nodes() if it.clickable and it.top < 150]
    for at, it in enumerate(icons[-7:]):
        touch(it.x, it.y, 3)
        show(f"p6-top-{at}")
        shell("input tap 1280 1500")
        time.sleep(2)
else:  # CapCraft: whose fault is the end
    package = APPS["capcraft"]
    for how in ("with Guppy", "without Guppy"):
        if how == "without Guppy":
            hook("remove")
            time.sleep(8)
            print("OWNERS", shell("dpm list-owners"), shell("pm list packages | grep -c capcraft"), flush=True)
            shell("settings put secure accessibility_enabled 0")
        for at in range(3):
            shell(f"am force-stop {package}; logcat -b crash -c; logcat -c; am start -W -n $(cmd package resolve-activity --brief {package} | tail -1)")
            time.sleep(15)
            print(f"CAP {how} {at}: {'in front' if on_top(package) else 'gone'}, process {shell(f'pidof {package}').strip() or 'none'}", flush=True)
            if at == 0:
                shot(f"app-toon-cap-{how.split()[0]}")
                print("CAPLOG", shell("logcat -d -b crash -v brief | cut -c1-200 | grep -v ' x[0-9]\\|    r' | tail -60"), flush=True)
                print("CAPLOG", shell("logcat -d -v brief | grep -iE 'capcraft|vulkan|codec|ffmpeg|rust|native' | grep -v ActivityTaskManager | tail -30 | cut -c1-220"), flush=True)
end()
