#!/usr/bin/env python3
"""Trial, not for main: the first four minutes of files.py, for the app that saves."""
import os
import pathlib
import subprocess
import sys

os.environ["TRIAL_SECONDS"] = "200"
try:
    exec(compile(pathlib.Path(__file__).with_name("trial_drive.py").read_text().replace("check=False)", "check=False, timeout=100)").replace("os._exit(subprocess", "print(subprocess"), "trial_drive.py", "exec"))
except subprocess.TimeoutExpired:
    pass
import re
subprocess.run(["adb", "shell", "logcat -d -b all -v time | grep -E 'am_kill|am_proc_died|am_crash|am_anr|Guppy|FATAL|AndroidRuntime|am_low_memory|lowmemorykiller' | grep -v 'content.Content' | tail -90 | cut -c1-260"], check=False)
