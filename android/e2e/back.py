#!/usr/bin/env python3
"""Trial: does the app come back after the lock page?"""
import os, time
from tablet import adb, check, end, hook, on_top, reset_done, set_up, shell, state, until
CHROME = "com.android.chrome"
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state()); time.sleep(5)
bad = 0
for n in range(20):
    if n % 2 == 0: shell(f"pm clear {CHROME}")
    shell("input keyevent KEYCODE_HOME"); time.sleep(2)
    shell("logcat -c"); shell(f"monkey -p {CHROME} -c android.intent.category.LAUNCHER 1")
    opened = until(lambda: on_top(CHROME), 20); time.sleep(2 if n % 4 < 2 else 0.2)
    hook("lock"); locked = until(lambda: on_top("HomeActivity"), 20); time.sleep(2); hook("unlock")
    back = until(lambda: on_top(CHROME), 20); bad += not back
    print("ROUND", n, "opened", bool(opened), "locked", bool(locked), "BACK" if back else "NOT BACK", "|", [l.split("BACK ")[-1] for l in shell("logcat -d -s Guppy:*").splitlines() if "BACK " in l or "led away" in l], flush=True)
print("ROUNDS not back:", bad, "of 20", flush=True)
end()
