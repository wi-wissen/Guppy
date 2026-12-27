#!/usr/bin/env python3
"""Does "Always" in Android's dialog for choosing an app outlive the reset?"""
import re
import time

from tablet import check, end, find, hook, nodes, reset_done, shell, shot, state, until

WAYS = {
    "send text": "-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT x",
    "show a text file": "-a android.intent.action.VIEW -t text/plain -d content://media/external/file/1",
    "show a picture": "-a android.intent.action.VIEW -t image/png -d content://media/external/file/1",
    "a PDF": "-a android.intent.action.VIEW -t application/pdf -d content://media/external/file/1",
    "a map": "-a android.intent.action.VIEW -d geo:0,0",
}


def top():
    lines = [line for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line]
    return (re.findall(r"u0 (\S+)", lines[0]) or ["?"])[0] if lines else "?"


def kept():
    """Every stored choice: hash and activity, as Android prints them."""
    return sorted(set(re.findall(r"^\s+[0-9a-f]+ (\S+/\S+)\s*$", shell("dumpsys package preferred"), re.M)))


def ask(way):
    shell("input keyevent HOME")
    time.sleep(1)
    shell("am start " + WAYS[way])
    time.sleep(4)
    return "ResolverActivity" in top()


WAY = "show a text file"
VIEWER = "com.android.htmlviewer"


def choose():
    """The person says "Always". The app, if it is stored."""
    before = kept()
    if not ask(WAY):
        return None
    apps = [node for node in nodes() if any("HTML" in word for word in node.words)]
    if apps:
        shell(f"input tap {apps[-1].x} {apps[-1].y}")
        time.sleep(2)
    if "ResolverActivity" in top():
        always = find("Always", "ALWAYS")
        if always:
            shell(f"input tap {always.x} {always.y}")
            time.sleep(3)
    new = [entry for entry in kept() if entry not in before]
    return new and new[0].split("/")[0]


def look(text):
    asks = ask(WAY)
    stored = [entry for entry in kept() if VIEWER in entry]
    print(f"note  {text}: asks {asks}, in front {top()}, stored {stored}")
    return asks, bool(stored)


def about(package):
    lines = shell(f"dumpsys package {package}")
    return sorted(set(re.findall(r"(android\.permission\.\w+): granted=true", lines))), re.findall(r"enabled=\d|hidden=\w+", lines)[:2]


print("note  getPreferredActivities before:", hook("preferred"))
if not check("a choice is stored", choose() == VIEWER, kept()):
    end()
print("note  getPreferredActivities now:", hook("preferred"))
look("chosen")

# (a) hidden for a moment
shell(f"mkdir -p /data/data/{VIEWER}/files; echo kept > /data/data/{VIEWER}/files/mark")
before = about(VIEWER)
print("note  hidden:", hook("hide", f"--es package {VIEWER} --ez on true"))
print("note  stored while hidden:", [entry for entry in kept() if VIEWER in entry])
print("note  shown:", hook("hide", f"--es package {VIEWER} --ez on false"))
asks, stored = look("(a) hidden and shown again")
print(f"note  RESULT (a) the choice is gone: {asks and not stored}")
print("note  permissions before and after:", before == about(VIEWER), before, about(VIEWER))
print("note  its data:", shell(f"cat /data/data/{VIEWER}/files/mark").strip())
if not asks:
    print("note  hidden:", hook("hide", f"--es package {VIEWER} --ez on true"))
    look("(a2) asked while it is hidden")
    print("note  shown:", hook("hide", f"--es package {VIEWER} --ez on false"))
    asks, stored = look("(a2) and shown again")
    print(f"note  RESULT (a2) the choice is gone: {asks and not stored}")

# (b) an app the admin has set
if asks:
    print("note  chosen again:", choose())
    look("chosen again")
others = shell(f"cmd package query-activities --brief {WAYS[WAY]}")
print("note  who can open it:", others.replace("\n", " | ")[:600])
other = next((line.strip() for line in others.splitlines() if "/" in line and VIEWER not in line and "goldfish" not in line), None)
if other:
    print("note  set for all:", other, hook("prefer", f"--es component {other} --ez on true"))
    look("(b) set by the admin")
    print(f"note  RESULT (b) wins: {other.split('/')[0] in top()}")
    print("note  cleared:", hook("prefer", f"--es component {other} --ez on false"))
    asks, stored = look("(b) cleared again")
    print(f"note  RESULT (b) the old choice is gone afterwards: {asks and not stored}")
end()
