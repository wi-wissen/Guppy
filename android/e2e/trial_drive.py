#!/usr/bin/env python3
"""Trial, not for main: only the part of run.sh with the drive."""
import os
import pathlib
import subprocess
import sys

from tablet import check, reset_done, set_up, state, until

set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"},
        "netdrives.json": {"services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://10.0.2.2:8765/", "personal": True}]}]}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
sys.stdout.flush()
run = lambda: subprocess.run([sys.executable, str(pathlib.Path(__file__).with_name("files.py"))], check=False).returncode
os._exit(run() or run())
