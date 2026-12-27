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


print(shell("dumpsys package preferred")[:1500])
known = kept()
print("note  stored before:", known)
chosen = {}
for way in WAYS:
    if not ask(way):
        print(f"note  {way}: no choice, {top()}")
        continue
    before = kept()
    apps = [node for node in nodes() if node.words and not node.words & {"Always", "Just once", "ALWAYS", "JUST ONCE", "Share", "Open with", "Complete action using", "Guppy"}]
    apps = [node for node in apps if not any("Guppy" in word or "My files" in word for word in node.words)]
    if not apps:
        continue
    pick = apps[-1]
    shell(f"input tap {pick.x} {pick.y}")
    time.sleep(2)
    if "ResolverActivity" in top():  # it was only marked, or was the marked one already
        always = find("Always", "ALWAYS")
        shot("always-" + way.replace(" ", "-"))
        if always:
            shell(f"input tap {always.x} {always.y}")
            time.sleep(3)
    new = [entry for entry in kept() if entry not in before]
    again = ask(way)
    print(f"note  {way}: {sorted(pick.words)}, stored {new}, asks again {again}, {top()}")
    if new or not again:
        chosen[way] = again
check("at least one choice was stored", chosen)
stored = kept()
before = state().get("reset_time")
hook("reset")
until(lambda: state().get("reset_time") != before and reset_done(), 180)
time.sleep(8)
after = kept()
print("note  stored before the reset:", [entry for entry in stored if entry not in known])
print("note  stored after the reset:", [entry for entry in after if entry not in known])
check("no choice of the person is stored after the reset", not [entry for entry in after if entry not in known], after)
for way, asked in chosen.items():
    check(f"{way}: Android asks again", ask(way) or asked, top())
end()
