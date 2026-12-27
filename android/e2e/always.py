#!/usr/bin/env python3
"""Does the closing of settings throw anybody out of an app? Opens every app of the start screen and looks who leads away."""
import re
import time

from tablet import end, nodes, shell, shot


def top():
    lines = [line for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line]
    return (re.findall(r"u0 (\S+)", lines[0]) or ["?"])[0] if lines else "?"


def led():
    return shell("logcat -d -v time -s Guppy:I | grep 'led away'").strip().splitlines()


def look(name, command):
    shell("input keyevent HOME")
    time.sleep(1)
    before = len(led())
    shell(command)
    time.sleep(8)
    away = led()[before:]
    print(f"{'AWAY' if away else 'fine'}  {name}: {top()}  {away[:2]}", flush=True)
    if away:
        print("      " + shell("logcat -d -v time -s ActivityTaskManager:I | grep START | tail -6")[:1500])


look("Chrome with a text file", "am start -n com.android.chrome/com.google.android.apps.chrome.IntentDispatcher -a android.intent.action.VIEW -t text/plain -d content://media/external/file/1")
look("Chrome with a page", "am start -a android.intent.action.VIEW -d https://example.org")
apps = sorted(set(re.findall(r"^\s*([\w.]+)/[\w.$]+$", shell("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER"), re.M)))
for app in apps:
    if "goldfish" not in app and app != "com.android.settings":
        look(app, f"monkey -p {app} -c android.intent.category.LAUNCHER 1 >/dev/null")
shell("input keyevent HOME; am start -a android.intent.action.VIEW_SAFETY_CENTER_QS")
time.sleep(4)
shot("safety")
print("note  titles of all windows:", [line.strip() for line in shell("dumpsys window windows").splitlines() if "mAttrs" in line or "Window #" in line][:12])
end()
