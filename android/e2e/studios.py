#!/usr/bin/env python3
"""A trial, not for main: what ProCraft and CapCraft show, step by step."""
import os
import time

from tablet import check, end, nodes, on_top, reset_done, said, set_up, shell, shot, standard_without, state, until

APPS = {"procraft": "io.github.artcraftandroid.procraft", "capcraft": "io.github.artcraftandroid.capcraft"}
set_up({"device.json": {"room": "Bio", "number": "07"}, "admin.json": {"password": "e2e-password"},
        "android.json": {"remove": standard_without("painting", "video-studio")}}, os.environ["GUPPY_APK"], standard=True)
until(reset_done, 180)
before = state().get("reset_time")
check("both are there", until(lambda: all(it in shell("pm list packages --user 0") for it in APPS.values()), 1500), shell("logcat -d -s Guppy:* | tail -20"))
until(lambda: state().get("reset_time") != before and reset_done(), 120)
front = lambda: shell("dumpsys activity activities | grep -m1 ResumedActivity").strip().splitlines()[0]


def show(name):
    shot(f"app-toon-{name}")
    print(f"STEP {name}: {front()}", flush=True)
    for it in nodes():
        if it.words or it.clickable:
            print("   ", sorted(it.words), (it.left, it.top, it.right, it.bottom), "click" if it.clickable else "", flush=True)


for name, package in APPS.items():
    shell(f"cmd locale set-app-locales {package} --user 0 --locales de-DE; logcat -b crash -c")
    print("RIGHTS", name, " ".join(shell(f"dumpsys package {package} | grep -E 'permission.*granted='").split()), flush=True)
    shell(f"monkey -p {package} -c android.intent.category.LAUNCHER 1")
    check(f"{name} opens", until(lambda: on_top(package), 60), front())
    time.sleep(12)
    show(f"{name}-1")
    time.sleep(25)
    check(f"{name} stays", on_top(package), (front(), shell("logcat -d -b crash -v brief | tail -40")))
    show(f"{name}-2")
    shell("input keyevent HOME")
    time.sleep(3)
end()
