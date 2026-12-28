#!/usr/bin/env python3
"""A trial, not for main: a new day, several times."""
import os
import subprocess
import sys
import time

from tablet import reset_done, set_up, shell, until

set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}}, os.environ["GUPPY_APK"])
until(reset_done, 120)
time.sleep(5)
bad = 0
for at in range(4):
    print(f"\n##### round {at + 1}", shell("date"), flush=True)
    bad += subprocess.run([sys.executable, os.path.join(os.path.dirname(__file__), "new_day.py"), "com.android.chrome"]).returncode
sys.exit(bad > 0)
