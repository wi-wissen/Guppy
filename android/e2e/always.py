#!/usr/bin/env python3
"""Does "Always" in Android's dialog for choosing an app outlive the reset?"""
import re
import time

from tablet import check, end, find, hook, nodes, reset_done, shell, shot, until

ASK = "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT x"


def top():
    lines = [line for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line]
    return (re.findall(r"u0 (\S+)", lines[0]) or ["?"])[0] if lines else "?"


def kept():
    return [line.strip() for line in shell("dumpsys package preferred").splitlines() if "text/plain" in line or "mAlways" in line or "SEND" in line]


def ask():
    shell("input keyevent HOME")
    time.sleep(1)
    shell(ASK)
    time.sleep(4)
    return "ResolverActivity" in top()


print("note  before:", kept())
check("Android asks", ask(), top())
print("note  offered:", [sorted(node.words) for node in nodes() if node.words])
shot("always-0")
for name in ("Gmail", "Chrome", "Messages", "Save in My files", "In Meine Dateien speichern", "Bluetooth"):
    node = find(name)
    if node:
        shell(f"input tap {node.x} {node.y}")
        print("note  chosen:", name)
        break
time.sleep(2)
shot("always-1")
if "ResolverActivity" in top():
    always = find("Always", "ALWAYS")
    if always:
        shell(f"input tap {always.x} {always.y}")
        time.sleep(3)
shot("always-2")
print("note  stored:", kept(), "in front:", top())
if check("the choice counts in the session", not ask(), top()):
    print("note  opens at once:", top())
    hook("reset")
    time.sleep(2)
    until(reset_done, 120)
    time.sleep(8)
    print("note  stored after the reset:", kept())
    check("after the reset Android asks again", ask(), top())
end()
