#!/usr/bin/env python3
"""A trial, not for main: an app with a page of the settings in its window, opened again and again."""
import os
import re
import sys

src = open(os.path.join(os.path.dirname(__file__), "pupil.py"), encoding="utf-8").read()
head = src[:src.index('say("')] if 'say("' in src else src
exec(compile(head, "pupil.py", "exec"))
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
adb("install", "-r", opener_app())
set_up(FILES, os.environ["GUPPY_APK"])
until(reset_done, 180)
if os.environ["TURN"] == "2":
    shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS")
    time.sleep(5)
    shell("settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0")
    time.sleep(3)
print("RESULT service", state().get("accessibility"), flush=True)
from_all_apps("Opener")
bad = 0
for at in range(25):
    if not comes_back():
        bad += 1
        print(f"RESULT {at}: did not come back", flush=True)
        from_all_apps("Opener")
        comes_back()
    time.sleep(8 if at % 2 else 1)
    tap("To the settings")
    time.sleep(4)
    if "com.android.settings" in shell("dumpsys activity activities | grep -m1 ResumedActivity"):
        print(f"RESULT {at}: the settings stay", flush=True)
        bad += 1
    if not on_top(f"{OPENER}/"):
        from_all_apps("Opener")
print(f"RESULT {bad} of 25 bad")
end()
