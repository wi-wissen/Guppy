#!/usr/bin/env python3
"""An admin arranges the start screen with the finger: hold, drag, let go. As in the Pixel Launcher.

    GUPPY_APK      the test build
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)
    GUPPY_PHONE    not empty: on a screen of 360 x 640 dp

For a fresh emulator.
"""
import json
import os
import time

from tablet import APP, adb, applied, check, end, find, give_up, hook, on_top, reset_done, said, sees, set_up, shell, shot, state, tap, until

PHONE = bool(os.environ.get("GUPPY_PHONE"))
CANDIDATES = ("com.google.android.deskclock", "com.android.chrome", "com.google.android.contacts", "com.android.camera2",
              "com.google.android.calendar", "com.google.android.apps.photos", "com.google.android.apps.maps", "com.google.android.youtube")
FILE = "/sdcard/Download/guppy-startseite.json"


def home():
    """What is in force. Without an arrangement, or without an answer, that alone, so that a check can say it."""
    text = hook("arranged").replace('\\"', '"')
    try:
        return json.loads(text)
    except ValueError:
        return {"pages": None, "answer": text}


def drag(start, *ways, hold=1.0, steps_each=6):
    """[ways]: points, each with the seconds the finger waits there. One command, or every step would take its time.
    [steps_each]: 1 for onto another icon. On a slow emulator a finger that creeps there gives the others time to make room."""
    steps = [f"input motionevent DOWN {start[0]} {start[1]}", f"sleep {hold}"]
    x, y = start
    for to_x, to_y, wait in ways:
        for part in range(1, steps_each + 1):
            steps.append(f"input motionevent MOVE {x + (to_x - x) * part // steps_each} {y + (to_y - y) * part // steps_each}")
        steps.append(f"date +%s%3N; sleep {wait}")
        x, y = to_x, to_y
    steps.append("date +%s%3N")
    steps.append(f"input motionevent UP {x} {y}")
    times = [int(line) for line in shell("; ".join(steps)).split() if line.isdigit()]
    print(f"      waited: {[after - before for before, after in zip(times, times[1:])]} ms, with the way to the next place", flush=True)
    time.sleep(1.5)


def icon(name, seconds=15):
    """The middle of the picture. Android names the tile, or only the name below its picture."""
    found = []
    if not until(lambda: found.append(find(name)) or found[-1], seconds):
        shot(f"missing-{name}")
        give_up(f"{name} is on the screen", said())
    node = found[-1]
    is_tile = node.bottom - node.top > 60 * density
    return node.x, node.top + round((30 if is_tile else -38) * density)


def arranging():
    """From the start screen through the password."""
    # The device setup closes itself as soon as nobody sees it. Opened in that very moment, it would go again.
    time.sleep(3)
    shell(f"am start -n {APP}/.AdminActivity")
    if not until(lambda: on_top("AdminActivity"), 20):
        give_up("the device setup opens", shell("dumpsys activity activities | grep ResumedActivity"))
    time.sleep(2)
    shell("input text e2e-password; input keyevent ENTER")
    sees("Apps", seconds=30)
    tap("Apps")
    tap("Arrange the start screen")
    return sees("Done")


def in_front(name):
    node = find(name)
    return node is not None and 0 <= node.x < width


print("== Setup", flush=True)
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"}}, os.environ["GUPPY_APK"])
check("the first reset is done", until(reset_done, 120), state())
if PHONE:
    shell("wm size 1080x1920; wm density 480")
    time.sleep(5)
size = shell("wm size").strip().splitlines()[-1].split()[-1].split("x")
width, height = map(int, size)
if not PHONE:
    width, height = max(width, height), min(width, height)
density = int(shell("wm density").strip().splitlines()[-1].split()[-1]) / 160
there = [app for app in CANDIDATES if "Activity" in shell(f"cmd package resolve-activity --brief -c android.intent.category.LAUNCHER {app}") or "/" in shell(f"cmd package resolve-activity --brief -c android.intent.category.LAUNCHER {app}")]
names = {app: hook("label", f"--es package {app}") for app in there}
print("      ", names, flush=True)
if len(there) < 6:
    give_up("enough apps for this test", names)
a, b, c, d, e, new = there[:6]
start = {"dock": [], "pages": [[a, b, {"folder": "School", "items": [c]}], [d, e]]}
answer = hook("arrange", "--es home '" + json.dumps(start) + "'")
applied()
if home()["pages"] != start["pages"]:
    give_up("a start screen with two pages", (answer, home()))
check("a start screen with two pages", True)

print("\n== With the finger", flush=True)
check("behind the password", arranging(), said())
shot("arrange-start")
first = icon(names[a])
drag(icon(names[b]), (first[0] - round(45 * density), first[1], 1.2))
check("an icon goes to another place", icon(names[b])[0] < icon(names[a])[0], (icon(names[b]), icon(names[a])))
shot("arrange-moved")
drag(icon(names[a]), (*icon("Folder School"), 0.3), steps_each=1)
check("and into a folder", not find(names[a]), said())

for swipe in range(1, 4):  # a slow emulator can miss one; the log says how many it took
    shell(f"input swipe {width // 2} {height * 2 // 3} {width // 2} {height // 6} 600")
    if sees("Search apps", seconds=8):
        break
print(f"      swipes: {swipe}", flush=True)
check("a swipe opens all apps", find("Search apps"), said())
time.sleep(1)
from_all = icon(names[new])
# At the edge a page turns every half second, up to a new one beyond the last. How long a finger of "input" stays there is up
# to the emulator, so it stays until the end is reached for certain. One page further: ArrangeTest.
drag(from_all, (width // 2, height // 2, 0.8), (width - round(8 * density), height // 2, 2.5), (width // 2, height // 2, 1.0))
check("an app from there goes to a new page", in_front(names[new]) and not in_front(names[d]), said())
shot("arrange-new-page-app")
shell(f"input swipe {width // 4} {height // 2} {width * 3 // 4} {height // 2} 200")
time.sleep(1.5)
check("the second page is as before", in_front(names[d]) and in_front(names[e]) and not in_front(names[new]), said())
drag(icon(names[d]), (*icon(names[e]), 0.4), steps_each=1)
check("one on another makes a folder", sees("Folder Folder", seconds=5), said())
drag(icon("Folder Folder"), (width - round(8 * density), height // 2, 2.5), (width // 2, height // 2, 0.8))
check("the folder goes to a new page", in_front("Folder Folder") and not in_front(names[new]), said())
shot("arrange-new-page")
shell(f"input swipe {width // 4} {height // 2} {width * 3 // 4} {height // 2} 200")
time.sleep(1.5)
drag(icon(names[new]), (width // 2, round(60 * density), 0.6))
check("an icon goes away at the top", not find(names[new]), said())
check("nothing is in force yet", home()["pages"] == start["pages"], home())
tap("Done")
time.sleep(1)
applied()
wanted = [[b, {"folder": "School", "items": [c, a]}], [{"folder": "Folder", "items": [e, d]}]]
check("then all of it is", until(lambda: home()["pages"] == wanted, 10), home())
shell("input keyevent HOME")
check("the start screen shows it", until(lambda: on_top("HomeActivity") and in_front(names[b]) and not find(names[new]), 20), said())
shot("arrange-done")

print("\n== Broken off", flush=True)
arranging()
drag(icon(names[b]), (width // 2, round(60 * density), 0.6))
check("one is away", not find(names[b]), said())
shell("input keyevent SLEEP")
time.sleep(3)
shell("input keyevent WAKEUP; wm dismiss-keyguard")
time.sleep(3)
check("nothing has changed when the screen was off", home()["pages"] == wanted, home())
check("the device setup is closed", until(lambda: not on_top("AdminActivity"), 10), said())
check("the next time it goes on", arranging() and not find(names[b]) and (PHONE or find("This was not finished the last time.")), said())
tap("More")
tap("Discard")
check("it asks first", sees("Discard the changes?", seconds=5), said())
tap("Discard")
check("and is as before", home()["pages"] == wanted, home())

print("\n== To the website", flush=True)
shell("input keyevent HOME")
arranging()
tap("More")
tap("Save for the whole school")
check("Android asks where", sees("SAVE", "Save", seconds=30), said())
shot("arrange-file")
save = find("SAVE", "Save")
shell(f"input tap {save.x} {save.y}")
check("the file is there", until(lambda: "pages" in shell(f"cat {FILE}"), 20), shell("ls -la /sdcard/Download"))
try:
    written = json.loads(shell(f"cat {FILE}"))
except ValueError:
    written = {}
check("with what was arranged", written.get("home", {}).get("pages") == wanted, written)
check("and the names", written.get("names", {}).get(b) == names[b], written)
check("the page is still open", sees("Done", seconds=10), said())
tap("More")
tap("Save for the whole school")
sees("SAVE", "Save", seconds=30)
shell("input keyevent SLEEP")
time.sleep(3)
shell("input keyevent WAKEUP; wm dismiss-keyguard")
time.sleep(3)
for _ in range(3):
    if on_top("HomeActivity"):
        break
    shell("input keyevent BACK")
    time.sleep(1.5)
check("nobody gets behind the password with a dialog left open", not find("Done") and not find("Arrange the start screen"), said())

print("\n== Afterwards", flush=True)
last = state().get("reset_time")
hook("reset")
check("a reset runs", until(lambda: state().get("reset_time") != last and reset_done(), 180), state())
check("the arrangement stays", home()["pages"] == wanted, home())
hook("arrange")
applied()
check("until somebody goes back to the school's", hook("arranged") == "school", hook("arranged"))
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", APP not in crash, crash[-2500:])
end()
