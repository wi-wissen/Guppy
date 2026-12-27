#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""What trial_documentsui.py and trial_material.py share: a tablet, a Samba, and hands to use an app.

Every step stands alone: a failure is written down and the next step goes on. Pictures are printed as base64 (lines "IMG name part text"), because the log is all
that can be read from everywhere.
"""
import base64
import json
import os
import pathlib
import re
import shlex
import subprocess
import tempfile
import time
import traceback
import xml.etree.ElementTree as ET

APP = "io.github.wi_wissen.goldfish"
work = pathlib.Path(tempfile.mkdtemp(prefix="guppy-trial-"))
work.chmod(0o755)
share, school = work / "home", work / "schule"


def adb(*args, timeout=90, **more):
    try:
        done = subprocess.run(["adb", *map(str, args)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout, **more)
    except subprocess.TimeoutExpired:
        return "(adb does not answer)"
    return done.stdout.decode(errors="replace").replace("\r", "")


def shell(command):
    return adb("shell", command)


def hook(command, *extras):
    text = shell(" ".join(map(shlex.quote, ["am", "broadcast", "-n", f"{APP}/.E2eReceiver", "--es", "do", command, *extras])))
    return text[text.index('data="') + 6:text.rindex('"')] if 'data="' in text else text.strip()


def until(condition, seconds=20):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if condition():
            return True
        time.sleep(1)
    return False


def say(text):
    print(text, flush=True)


def result(name, good, detail=""):
    say(f"{'YES ' if good else 'NO  '} {name}" + (f"   [{str(detail)[:400]}]" if detail != "" else ""))
    return good


def front():
    """The activity in front."""
    found = re.search(r"(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:].*? ([\w.]+/[\w.$]+)", shell("dumpsys activity activities"))
    return found[1] if found else "?"


def picture(name):
    raw, small = work / "s.png", work / "s.webp"
    raw.write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=subprocess.PIPE, timeout=60).stdout)
    subprocess.run(["cwebp", "-quiet", "-q", "45", "-resize", "1000", "0", str(raw), "-o", str(small)], check=False)
    if small.exists():
        text = base64.b64encode(small.read_bytes()).decode()
        for part in range(0, len(text), 6000):
            say(f"IMG {name} {part // 6000:03d} {text[part:part + 6000]}")
        small.unlink()


def nodes():
    """What is on the screen: (text, description, id, bounds, flags). Android stops accessibility services for this."""
    for _ in range(4):
        shell("uiautomator dump /data/local/tmp/ui.xml")
        text = adb("exec-out", "cat", "/data/local/tmp/ui.xml")
        try:
            found = []
            for node in ET.fromstring(text[text.index("<?xml"):]).iter("node"):
                left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                found.append({"text": node.get("text"), "desc": node.get("content-desc"), "id": node.get("resource-id").split("/")[-1],
                              "x": (left + right) // 2, "y": (top + bottom) // 2, "package": node.get("package"),
                              "enabled": node.get("enabled") == "true"})
            return found
        except (ValueError, ET.ParseError):
            time.sleep(1)
    return []


def shown(limit=70):
    words = [n["text"] or f"({n['desc']})" for n in nodes() if n["text"] or n["desc"]]
    return " | ".join(words[:limit])


def find(pattern, key="text", seconds=8):
    end = time.monotonic() + seconds
    while True:
        for node in nodes():
            if any(re.fullmatch(pattern, node[k] or "") for k in key.split(",")):
                return node
        if time.monotonic() > end:
            return None


def finger(x, y, seconds=0.1):
    """A touch. On Android 11 "input" sends touches of an unknown kind, which the file app does not take for a finger;
    the console of the emulator moves its touch screen itself."""
    if not finger.api:
        finger.api = int(shell("getprop ro.build.version.sdk").strip() or 0)
    if finger.api < 31:
        answer = adb("emu", "event", "mouse", x, y, 0, 1)
        time.sleep(seconds)
        answer += adb("emu", "event", "mouse", x, y, 0, 0)
        if "KO" not in answer and "error" not in answer:
            return
        say(f"the console does not touch: {answer.strip()[:200]}")
    shell(f"input swipe {x} {y} {x} {y} {int(seconds * 1000)}" if seconds > 0.5 else f"input tap {x} {y}")


finger.api = 0


def tap(pattern, key="text,desc", hold=False, seconds=8):
    node = find(pattern, key, seconds)
    if node is None:
        raise LookupError(f"not on the screen: {pattern}; there: {shown()}")
    x, y = node["x"], node["y"]
    finger(x, y, 0.9 if hold else 0.1)
    time.sleep(1.5)
    return node


def press(*names):
    """The first of these buttons, in this order: "OK" goes before "Rename", which is also the title of the question."""
    there = nodes()
    for name in names:
        for node in there:
            if name in (node["text"], node["desc"]):
                finger(node["x"], node["y"])
                time.sleep(1.5)
                return name
    raise LookupError(f"none of {names}; there: {shown()}")


def select(pattern):
    """Selects a file by holding it. Not every Android takes the same gesture from the shell for a long press."""
    before = shown()
    for seconds in (0.9, 2.5):
        node = find(pattern, "text")
        if node is None:
            raise LookupError(f"not on the screen: {pattern}; there: {shown()}")
        finger(node["x"], node["y"], seconds)
        time.sleep(1.5)
        if re.search(r"\b1 selected|\| 1 \||\(Cancel\)|\(Close\)|\(Delete\)", shown()) and shown() != before:
            return
        say(f"nothing selected after {seconds} s")
    raise LookupError(f"not selected: {pattern}; there: {shown()}")


def more():
    tap("More options", "desc")
    words = shown(30)
    return words


def back(times=1):
    for _ in range(times):
        shell("input keyevent BACK")
        time.sleep(1)


def view(how="root", drive=0):
    for name in ("com.android.documentsui", "com.google.android.documentsui"):
        shell(f"am force-stop {name}")      # no question of the step before
    answer = hook("file_app", "--es", "how", how, "--ei", "drive", str(drive))
    time.sleep(4)
    return answer


def step(name):
    def run(work_):
        if not re.search(os.environ.get("TRIAL_ONLY", ""), name):
            return work_
        say(f"\n== {name}")
        try:
            work_()
        except Exception as error:  # noqa: BLE001 - every step stands alone
            result(name, False, f"{type(error).__name__}: {error}")
            say("".join(traceback.format_exc().splitlines(True)[-3:]))
            picture("fail-" + re.sub(r"\W+", "-", name)[:40])
        return work_
    return run


def samba():
    own = work / "samba"
    for name in ("private", "lock", "state", "cache", "pid", "ncalrpc"):
        (own / name).mkdir(parents=True)
    share.mkdir()
    school.mkdir()
    (share / "Aufsatz.txt").write_text("vom Laptop\n")
    (share / "Zweites.txt").write_text("zwei\n")
    (share / "Drittes.txt").write_text("drei\n")
    (share / "Physik").mkdir()
    (share / "Physik/Versuch.txt").write_text("Pendel\n")
    (school / "Arbeitsblatt.txt").write_text("Aufgabe 1\n")
    (own / "smb.conf").write_text(f"""[global]
server role = standalone server
smb ports = 445
disable netbios = yes
server min protocol = SMB2_10
private dir = {own}/private
lock directory = {own}/lock
state directory = {own}/state
cache directory = {own}/cache
pid directory = {own}/pid
ncalrpc dir = {own}/ncalrpc
log file = {own}/smbd.log
load printers = no
[mia]
path = {share}
valid users = mia
read only = no
[schule]
path = {school}
valid users = mia
read only = yes
""")
    subprocess.run(["sudo", "useradd", "--system", "--no-create-home", "--shell", "/usr/sbin/nologin", "mia"], check=False)
    subprocess.run(["sudo", "chown", "root:root", *(str(own / it) for it in ("private", "lock", "state", "cache", "pid", "ncalrpc"))], check=True)
    subprocess.run(["sudo", "chown", "-R", "mia", str(share), str(school)], check=True)
    subprocess.run(["sudo", "smbpasswd", "-c", str(own / "smb.conf"), "-s", "-a", "mia"], input=b"example-mia\nexample-mia\n", check=True)
    subprocess.run(["sudo", "smbd", "-D", "-s", str(own / "smb.conf")], check=True)


def files_in(folder):
    return sorted(subprocess.run(["sudo", "ls", str(folder)], stdout=subprocess.PIPE).stdout.decode().split("\n")[:-1])


def content(path):
    return subprocess.run(["sudo", "cat", str(path)], stdout=subprocess.PIPE).stdout.decode(errors="replace")


def set_up():
    adb("wait-for-device")
    adb("root")
    time.sleep(2)
    adb("wait-for-device")
    say(adb("install", "-r", os.environ["GUPPY_APK"], timeout=180).strip())
    until(lambda: "Success" in shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver"), 60)
    for right in ("PROJECT_MEDIA", "MANAGE_EXTERNAL_STORAGE"):
        shell(f"cmd appops set {APP} {right} allow")
    shell(f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS")
    drives = [{"name": "Eigener Ordner", "url": "smb://10.0.2.2/{user}", "personal": True}, {"name": "Schule", "url": "smb://10.0.2.2/schule"}]
    for name, data in {
        "device.json": {"version": 1, "room": "trial", "number": "01"},
        "admin.json": {"version": 1, "password": "e2e-password"},
        "network.json": {"version": 1, "wifi": {"ssid": "AndroidWifi", "password": ""}},
        "netdrives.json": {"version": 1, "services": [{"name": "Schule", "drives": drives}]},
    }.items():
        adb("shell", f"content write --uri content://{APP}.setup/{name}", input=json.dumps(data).encode())
    hook("keep_usb")
    say(shell(f"am broadcast -n {APP}/.setup.FinishReceiver").strip()[-200:])
    time.sleep(13)
    for _ in range(5):
        if until(lambda: '"finished":true' in hook("state"), 25):
            break
        adb("kill-server")
        adb("start-server")
    adb("root")
    time.sleep(3)
    until(lambda: '"resetting":false' in hook("state"), 60)
    shell("locksettings set-disabled true; svc power stayon true; input keyevent WAKEUP")
    say("state " + hook("state"))
    if '"finished":true' not in hook("state"):
        say("the setup was refused: " + shell("logcat -d -s Guppy:*")[-1500:])
        raise SystemExit(1)


def sign_in():
    return hook("sign_in", "--es", "user", "mia", "--es", "password", "example-mia") or "ok"


def the_end():
    say("\n== Android's messages")
    say("\n".join(it for it in adb("logcat", "-d", "-s", "Guppy:*", "AndroidRuntime:E", timeout=120).splitlines() if "GuppyE2e" not in it)[-5000:])
    pid = work / "samba/pid/smbd.pid"
    subprocess.run(["sudo", "sh", "-c", f"kill $(cat {pid})"], check=False)
