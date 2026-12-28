#!/usr/bin/env python3
"""Trial, not for main: the first four minutes of files.py, for the app that saves."""
import os
import pathlib
import subprocess
import sys

os.environ["TRIAL_SECONDS"] = "200"
exec(compile(pathlib.Path(__file__).with_name("trial_drive.py").read_text().replace("check=False)", "check=False, timeout=200)").replace("os._exit(subprocess", "print(subprocess"), "trial_drive.py", "exec"))
