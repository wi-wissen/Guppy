#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The desktop mode with a simulated monitor, and a monitor that only repeats the tablet.

    desktop.py KEY DEVICE TEST-APP     (called by run.sh; "adb forward tcp:47100 tcp:47100" must be set)

Android itself provides the monitor (developer option "simulate secondary displays"). What a teacher's commands do on a
monitor with an app is in classroom.py, part "monitor". Prints "ok" and "FAIL" lines as run.sh does. Only
the standard library is needed.
"""
import json
import re
import shlex
import subprocess
import sys
import tempfile
import threading
import time

KEY, DEVICE, TEST_APP = sys.argv[1:4]
APP = "io.github.wi_wissen.goldfish"
MONITOR = "1280x720/160"


def shell(command):
    done = subprocess.run(["adb", "shell", command], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=90)
    return done.stdout.decode(errors="replace").replace("\r", "")


def hook(receiver, command, **extras):
    words = ["am", "broadcast", "-n", f"{APP}/.{receiver}", "--es", "do", command]
    for name, value in extras.items():
        words += ["--es", name, value]
    text = shell(" ".join(map(shlex.quote, words)))
    return text[text.index('data="') + 6:text.rindex('"')] if 'data="' in text else text


def asked(receiver):
    try:
        return json.loads(hook(receiver, "state"))
    except ValueError:
        return {}


def desktop():
    return asked("E2eDesktopReceiver")


def windows():
    """Display → names of the windows that are visible there, the top one first."""
    found = {}
    for part in re.split(r"\n(?=  Window #\d+ Window\{)", shell("dumpsys window windows")):
        name = re.match(r"  Window #\d+ Window\{\w+ u\d+ ([^}]*)\}", part)
        display = re.search(r"mDisplayId=(\d+)", part)
        if name and display and "isOnScreen=true" in part and "isVisible=false" not in part:
            kind = re.search(r"\bty=(\w+)", part)
            found.setdefault(int(display[1]), []).append((name[1].strip(), kind[1] if kind else ""))
    return found


def apps_on(display):
    """The windows of apps and pages, without bars and notes above them."""
    return [name for name, kind in windows().get(display, []) if "/" in name and kind in ("BASE_APPLICATION", "APPLICATION", "1", "2")]


def top(display):
    return (apps_on(display) or [""])[0]


def until(condition, seconds=20):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        try:
            if condition():
                return True
        except subprocess.TimeoutExpired:
            pass
        time.sleep(0.5)
    return False


def check(name, good, detail=""):
    if callable(good):
        good = until(good)
    if not good:        # what it looks like now, not before the waiting
        detail = detail() if callable(detail) else detail or windows()
    print(f"ok    {name}" if good else f"FAIL  {name}\n      {str(detail)[:900]}", flush=True)
    return good


class Teacher:
    """The connection for commands, as classroom.py opens it."""

    def __init__(self):
        known = tempfile.NamedTemporaryFile("w", suffix=".known_hosts", delete=False)
        known.write("@cert-authority * " + open(KEY + ".pub").read())
        known.close()
        self.process = subprocess.Popen(
            ["ssh", "-T", "-p", "47100", "-i", KEY, "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes",
             "-o", f"HostKeyAlias={DEVICE}", "-o", f"UserKnownHostsFile={known.name}", "-o", "GlobalKnownHostsFile=/dev/null",
             "-o", "StrictHostKeyChecking=yes", "-o", "HostKeyAlgorithms=ssh-ed25519-cert-v01@openssh.com",
             "goldfish-classroom@127.0.0.1"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        self.state, self.pictures = {}, 0
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        while line := self.process.stdout.readline():
            header = json.loads(line)
            payload = self.process.stdout.read(header["size"]) if "size" in header else b""
            if header.get("type") == "state":
                self.state = header
            self.pictures += bool(payload)

    def send(self, **message):
        self.process.stdin.write(json.dumps(message).encode() + b"\n")
        self.process.stdin.flush()


def displays():
    return {int(it) for it in re.findall(r"mDisplayId=(\d+)", shell("dumpsys display"))} - {0}


def connect():
    shell(f"settings put global overlay_display_devices {MONITOR}")


def disconnect():
    shell("settings delete global overlay_display_devices")


def desktop_mode(on):
    answer = hook("E2eDesktopReceiver", "android_json", content=json.dumps(
        {"version": 1, "kiosk": {"enabled": False, "packages": [TEST_APP]}, "desktop_mode": on}))
    check(f"desktop_mode {str(on).lower()} is in force", lambda: desktop().get("allowed") is on, answer)


def mirrors(monitor):
    """Android repeats the tablet on a monitor as long as nothing has a window of its own there."""
    return not windows().get(monitor)


def tests():
    if not check("the teacher is connected", lambda: teacher.state):
        return
    shell("input -d 0 keyevent HOME")
    # An emulator has a keyboard, so the tablet shows the desktop even without a monitor.
    check("no monitor is there", lambda: desktop().get("monitor") == -1, desktop)
    # The recording of the screen is a display for Android, too.
    teacher.send(cmd="pictures", on=True)
    check("a teacher sees the tablet", lambda: teacher.pictures > 0, teacher.state)
    time.sleep(3)
    check("the recording is no monitor", desktop().get("monitor") == -1, desktop)
    check("and no page of the desktop is open in it", "DesktopActivity" not in str(windows()))
    teacher.send(cmd="pictures", on=False)
    until(lambda: not displays())

    connect()
    if not check("the app notices the monitor", lambda: desktop().get("monitor", -1) > 0, desktop()):
        return
    monitor = desktop()["monitor"]
    check("taskbar and start menu are on the monitor", lambda: "DesktopActivity" in top(monitor))
    check("the tablet keeps a page of its own", lambda: top(0).startswith(APP) and "DesktopActivity" not in " ".join(apps_on(0)))
    check("and shows the desktop too", desktop().get("active") is True, desktop())

    answer = hook("E2eDesktopReceiver", "open", package=TEST_APP)
    check("an app opens from the taskbar on the monitor", lambda: TEST_APP in top(monitor), answer + str(windows()))
    check("and not on the tablet", TEST_APP not in " ".join(apps_on(0)))
    if int(shell("getprop ro.build.version.sdk")) >= 33:  # Android 11 hides this monitor from accessibility services, so nobody knows what is open there
        import os
        lost = 0
        for number in range(int(os.environ.get("LATE_ROUNDS", "1"))):
            time.sleep(3)
            answer = hook("E2eDesktopReceiver", "late")
            time.sleep(6)
            if TEST_APP not in top(monitor):
                lost += 1
                hook("E2eDesktopReceiver", "open", package=TEST_APP)
        print(f"note  {lost} times above the app", flush=True)
        def alive():
            return shell(f"pidof {APP}").split()[:1]
        living, plugged = alive(), 0
        for number in range(int(os.environ.get("PLUG_ROUNDS", "0"))):
            disconnect()
            until(lambda: desktop().get("monitor") == -1, 20)
            known = displays()
            connect()
            until(lambda: displays() - known, 20)
            shell("input tap 300 500")  # Android notices an app that stands still only when it has something for it
            hook("E2eDesktopReceiver", "open", package=TEST_APP)
            until(lambda: desktop().get("monitor") not in (-1, None), 20)
            monitor = desktop().get("monitor")
            time.sleep(6)
            plugged += 1
        check(f"alive after {plugged} monitors", alive() == living, (living, alive()))
        print(shell(f"dumpsys activity exit-info {APP} | grep -E 'reason=|description=' | head -12"), flush=True)
    hook("E2eReceiver", "reset")
    until(lambda: not asked("E2eReceiver").get("resetting", True), 120)
    check("after a reset the desktop is there again", lambda: "DesktopActivity" in top(monitor))
    check("without the app from before", TEST_APP not in " ".join(apps_on(monitor)))

    disconnect()
    check("unplugged: the app notices it", lambda: desktop().get("monitor") == -1, desktop)
    check("the taskbar page does not move to the tablet", lambda: top(0).startswith(APP) and "DesktopActivity" not in " ".join(apps_on(0)))

    # desktop_mode false: the monitor repeats the tablet, and nothing of ours may end that.
    desktop_mode(False)
    before = displays()
    connect()
    if not check("desktop_mode false: a monitor is there", lambda: displays() - before, displays()):
        return
    monitor = max(displays() - before)
    time.sleep(5)
    check("no taskbar on it", mirrors(monitor) and not desktop().get("active"), (windows().get(monitor), desktop()))
    seen = teacher.pictures
    teacher.send(cmd="pictures", on=True)
    check("a teacher sees the tablet again", lambda: teacher.pictures > seen, teacher.state)
    time.sleep(4)
    check("the note \"Fernansicht aktiv\" does not end the mirroring", mirrors(monitor), windows().get(monitor))
    teacher.send(cmd="lock")
    check("the lock page is on the tablet", lambda: asked("E2eReceiver").get("locked_page") and "HomeActivity" in top(0))
    time.sleep(4)
    check("and the monitor repeats it", mirrors(monitor), windows().get(monitor))
    teacher.send(cmd="unlock")
    check("the lock ends", lambda: asked("E2eReceiver").get("lock_task") == 0, asked("E2eReceiver"))
    teacher.send(cmd="pictures", on=False)


teacher = Teacher()
shell("logcat -b crash -c")
disconnect()        # whatever a test before has left behind
until(lambda: not displays(), 30)
try:
    tests()
finally:
    disconnect()
    desktop_mode(True)
    teacher.process.kill()
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])
shell("input -d 0 keyevent HOME")
