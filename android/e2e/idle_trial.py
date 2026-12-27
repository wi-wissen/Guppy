#!/usr/bin/env python3
"""Trial, not for main: the reset at midnight in deep idle, and what is seen when the tablet falls asleep in the middle of it."""
import os
import re
import time

from tablet import APP, Picture, check, end, hook, on_top, reset_done, say, set_up, shell, shot, state, until

VICTIM = "com.android.chrome"
TRACE = f"/data/data/{VICTIM}/files/day-marker"
STATE = f"/data/user_de/0/{APP}/shared_prefs/state.xml"


def now():
    return int(shell("date +%s"))


def midnight():
    hours, minutes, seconds = map(int, shell("date +%H:%M:%S").split(":"))
    return now() + 86400 - hours * 3600 - minutes * 60 - seconds


def is_on():
    return "mWakefulness=Awake" in shell("dumpsys power | grep mWakefulness=")


def is_left():
    return "yes" in shell(f"test -e {TRACE} && echo yes")


def use():
    shell(f"mkdir -p /data/data/{VICTIM}/files; echo secret > {TRACE}; am start -a android.intent.action.VIEW -d data:text/html,%3Cbody%20bgcolor=red%3E {VICTIM}")
    check("an app is in use", until(lambda: on_top(VICTIM), 30))
    time.sleep(4)


def evening():
    """The screen off and deep idle, 25 s before midnight."""
    shell(f"cmd alarm set-time {midnight() - 25}000; input keyevent SLEEP")
    until(lambda: not is_on(), 10)
    until(lambda: shell("dumpsys deviceidle step deep; dumpsys deviceidle get deep").strip().endswith("IDLE"), 10)
    print("      idle " + shell("dumpsys deviceidle get light; dumpsys deviceidle get deep; date").replace("\n", " "))


set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
shell("settings put global auto_time 0; dumpsys battery unplug; settings put system screen_off_timeout 1800000")

say("Midnight in deep idle")
use()
evening()
seen = set()
stop = time.monotonic() + 90
while time.monotonic() < stop and is_left():
    for line in shell("dumpsys power | grep 'guppy:'; dumpsys deviceidle get deep").splitlines():
        seen.add(re.sub(r"ACQ=\S+", "", line.strip())[:140])
print("RESULT locks and idle while it runs:", seen)
check("emptied", until(lambda: not is_left() and reset_done(), 60), (state(), shell("date; dumpsys deviceidle get deep")))
print("RESULT " + shell("date").strip(), "report", state().get("reset_failures"), "screen on:", is_on())

for pause in ("0", "0.4", "1.2"):
    say(f"Asleep {pause} s after the reset has begun")
    shell("input keyevent WAKEUP")
    time.sleep(8)
    shell("input keyevent HOME")
    time.sleep(2)
    use()
    app = Picture()
    shot(f"before-{pause}")
    evening()
    pid = shell(f"pidof {APP}").strip()
    # As if the processor stopped: the app does not go on until somebody takes the tablet.
    print("      " + shell(f"n=0; while ! grep -q 'last_reset_boot\" value=\"-1\"' {STATE}; do n=$((n+1)); [ $n -gt 3000 ] && break; sleep 0.02; done; sleep {pause}; kill -STOP {pid}; echo stopped after $n; date").replace("\n", " "))
    time.sleep(15)
    print("RESULT the trace while it sleeps:", is_left())
    shell(f"kill -CONT {pid}; input keyevent WAKEUP")
    begin = time.monotonic()
    pictures = []
    for at in range(5):
        pictures.append(Picture())
        shot(f"taken-{pause}-{at}")
    spots = [(x / 8, y / 8) for x in range(1, 8) for y in range(1, 8)]
    alike = [round(sum(p.at(x * p.width, y * p.height) == app.at(x * app.width, y * app.height) for x, y in spots) / len(spots), 2) for p in pictures]
    done = until(lambda: not is_left() and reset_done(), 90)
    print(f"RESULT {pause}: like the app of the day before {alike}; finished {done} after {time.monotonic() - begin:.1f} s; {state().get('reset_failures')}")
end()
