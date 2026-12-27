#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The desktop mode with a simulated monitor, and what a teacher's commands do there.

    desktop.py KEY DEVICE TEST-APP     (called by run.sh; "adb forward tcp:47100 tcp:47100" must be set)

Android itself provides the monitor (developer option "simulate secondary displays"). Prints "ok" and "FAIL" lines as
run.sh does. Only the standard library is needed.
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
    print(f"ok    {name}" if good else f"FAIL  {name}\n      {str(detail or windows())[:900]}", flush=True)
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


def connect():
    shell(f"settings put global overlay_display_devices {MONITOR}")


def disconnect():
    shell("settings delete global overlay_display_devices")


def desktop_mode(on):
    answer = hook("E2eDesktopReceiver", "android_json", content=json.dumps(
        {"version": 1, "kiosk": {"enabled": False, "packages": [TEST_APP]}, "desktop_mode": on}))
    check(f"desktop_mode {str(on).lower()} is in force", lambda: desktop().get("allowed") is on, answer)


def covered(display):
    return top(display).startswith(APP) and TEST_APP not in " ".join(apps_on(display))


def lock_covers(monitor):
    teacher.send(cmd="lock")
    check("the lock page covers the tablet", lambda: asked("E2eReceiver").get("locked_page") and "HomeActivity" in top(0))
    check("and the monitor", lambda: covered(monitor))
    shell(f"am start --display {monitor} -a android.settings.SETTINGS")
    time.sleep(3)
    check("no other app gets in front of it there", covered(monitor))
    teacher.send(cmd="unlock")
    check("the lock ends", lambda: asked("E2eReceiver").get("locked_page") is False and asked("E2eReceiver").get("lock_task") == 0,
          asked("E2eReceiver"))


def note(monitor):
    """"Fernansicht aktiv" is a window of the accessibility service."""
    shown = windows()
    return [any(kind in ("ACCESSIBILITY_OVERLAY", "2032") for _, kind in shown.get(display, [])) for display in (0, monitor)]


def tests():
    if not check("the teacher is connected", lambda: teacher.state):
        return
    shell("input keyevent HOME")
    check("without a monitor there is no desktop mode", desktop().get("monitor") == -1 and not desktop().get("active"), desktop())

    connect()
    if not check("the app notices the monitor", lambda: desktop().get("monitor", -1) > 0, desktop()):
        return
    monitor = desktop()["monitor"]
    check("taskbar and start menu are on the monitor", lambda: "DesktopActivity" in top(monitor))
    check("the tablet keeps its own page", lambda: "HomeActivity" in top(0))
    check("and shows the desktop too", desktop().get("active") is True, desktop())

    answer = hook("E2eDesktopReceiver", "open", package=TEST_APP)
    check("an app opens on the monitor", lambda: TEST_APP in top(monitor), answer + str(windows()))
    check("and not on the tablet", TEST_APP not in " ".join(apps_on(0)))

    teacher.send(cmd="pictures", on=True)
    check("a teacher sees the tablet", lambda: teacher.pictures > 0, teacher.state)
    check("\"Fernansicht aktiv\" stands on both", lambda: note(monitor) == [True, True], f"tablet, monitor: {note(monitor)}")
    teacher.send(cmd="pictures", on=False)
    check("and goes away on both", lambda: note(monitor) == [False, False], f"tablet, monitor: {note(monitor)}")

    lock_covers(monitor)

    # The cover of a reset. The look takes a moment, so it is repeated while the reset is running.
    hook("E2eDesktopReceiver", "open", package=TEST_APP)
    until(lambda: TEST_APP in top(monitor))
    hook("E2eReceiver", "reset")
    seen = []
    while asked("E2eReceiver").get("resetting"):
        seen.append((covered(0), covered(monitor)))
    check("the reset covers both", seen and seen[-1] == (True, True), seen)
    check("afterwards the monitor shows the desktop again", lambda: "DesktopActivity" in top(monitor))
    check("without the app from before", TEST_APP not in " ".join(apps_on(monitor)))

    # Somebody connects a monitor to get past the lock page.
    disconnect()
    check("without the monitor the tablet goes on", lambda: desktop().get("monitor") == -1 and top(0).startswith(APP), desktop())
    teacher.send(cmd="lock")
    until(lambda: asked("E2eReceiver").get("locked_page"))
    connect()
    until(lambda: desktop().get("monitor", -1) > 0)
    monitor = desktop().get("monitor", -1)
    check("a monitor connected to a locked tablet is locked as well", lambda: covered(monitor))
    teacher.send(cmd="unlock")
    until(lambda: asked("E2eReceiver").get("lock_task") == 0)
    disconnect()
    until(lambda: desktop().get("monitor") == -1)

    # Without the desktop mode Android mirrors the tablet or shows an app there; the lock must hold all the same.
    desktop_mode(False)
    connect()
    found = []
    until(lambda: found.append(max(windows(), default=0)) or found[-1] > 0, 5)
    monitor = int((re.findall(r"^Display #([1-9]\d*)", shell("dumpsys activity activities"), re.M) or ["0"])[-1]) or found[-1]
    if check("desktop_mode false: the monitor is there", monitor > 0, shell("dumpsys activity activities | grep '^Display'")):
        check("no taskbar on it", "DesktopActivity" not in top(monitor) and not desktop().get("active"), desktop())
        shell(f"am start --display {monitor} -a android.settings.SETTINGS")
        time.sleep(2)
        lock_covers(monitor)


teacher = Teacher()
shell("logcat -b crash -c")
try:
    tests()
finally:
    disconnect()
    desktop_mode(True)
    teacher.process.kill()
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-600:])
shell("input keyevent HOME")
