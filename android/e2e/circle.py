#!/usr/bin/env python3
"""Trial: sets the tablet up again and again and looks why the lock task mode sometimes stays on after the reset."""
import os
import time

from tablet import APP, hook, reset_done, set_up, shell, state, until

FILES = {
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password"},
    "network.json": {"wifi": {"ssid": "AndroidWifi", "password": ""}},
    "netdrives.json": {"services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://10.0.2.2:8765/", "personal": True}]}]},
}
EVENTS = ("logcat -b events -d -v time | grep -E 'wm_(create|finish|destroy|restart|task_created|task_removed|on_stop|on_resume|new_intent|task_to_front|resume)|am_proc_died' "
          "| grep -E 'goldfish|nexuslauncher|wm_task' | cut -c1-230 | tail -60")


def starts():
    return int(shell("logcat -d -s ActivityTaskManager:I | grep 'START u0' | grep -c category.HOME").strip() or 0)


def dump(why):
    print(f"note  {why}\n" + shell("dumpsys activity activities | grep -A6 -E 'mLockTaskModeTasks|mLockTaskModeState'; "
                                  "dumpsys activity activities | grep -E 'Hist|\\* Task' | cut -c1-200") + shell(EVENTS), flush=True)


bad = 0
finish = time.monotonic() + 45 * 60
for turn in range(1, 60):
    if time.monotonic() > finish or bad >= 3:
        break
    if turn > 1:
        hook("remove")
        time.sleep(3)
    shell("logcat -b all -c")
    set_up(FILES, os.environ["GUPPY_APK"])
    done = until(reset_done, 180)
    first = [state().get("lock_task") for _ in range(4)]
    time.sleep(6)
    held = state().get("lock_task") == 1
    if held:
        dump("STILL ON")
    before = starts()
    shell("input keyevent HOME")
    time.sleep(6)
    opened = starts() - before
    top = shell("dumpsys activity activities | grep -m1 topResumed").strip()[:120]
    print(f"note  turn {turn}: reset {done}, mode {first}, still on {held}, {opened} starts after home, {top}", flush=True)
    if opened > 3 or held:
        bad += 1
        dump("after home")
print(f"note  {bad} bad of {turn}")
