#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: the drives of "Meine Dateien" in Android's own file app (DocumentsUI).

    GUPPY_APK=… trial_file_app.py       (a fresh emulator, Samba installed, sudo)

Walks through DocumentsUI as a person would and prints what is there. Every step stands alone: a failure is written
down and the next step goes on. Pictures are printed as base64 (lines "IMG name part text"), because the log is all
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


def tap(pattern, key="text,desc", hold=False, seconds=8):
    node = find(pattern, key, seconds)
    if node is None:
        raise LookupError(f"not on the screen: {pattern}; there: {shown()}")
    x, y = node["x"], node["y"]
    shell(f"input swipe {x} {y} {x} {y} 900" if hold else f"input tap {x} {y}")
    time.sleep(1.5)
    return node


def more():
    tap("More options", "desc")
    words = shown(30)
    return words


def back(times=1):
    for _ in range(times):
        shell("input keyevent BACK")
        time.sleep(1)


def view(how="root", drive=0):
    answer = hook("file_app", "--es", "how", how, "--ei", "drive", str(drive))
    time.sleep(4)
    return answer


def step(name):
    def run(work_):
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
        "android.json": {"version": 1, "quick_settings": "closed"},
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


def sign_in():
    return hook("sign_in", "--es", "user", "mia", "--es", "password", "example-mia") or "ok"


samba()
set_up()

say("\n== Which app")
say("api " + shell("getprop ro.build.version.sdk").strip())
say("documentsui packages: " + shell("pm list packages documentsui").strip().replace("\n", " "))
for name in ("com.android.documentsui", "com.google.android.documentsui"):
    say(name + " " + " ".join(re.findall(r"versionName=\S+|enabled=\d|suspended=\w+", shell(f"dumpsys package {name}"))[:4]))
say("start screen offers: " + hook("start_apps"))
say("sign-in " + sign_in())
for kind in ("root", "browse", "folder", "local"):
    say(f"{kind}: " + hook("file_app", "--es", "how", kind, "--ez", "start", "false"))


@step("Opens at the right drive")
def _():
    for how in ("root", "browse", "folder"):
        shell("input keyevent HOME")
        time.sleep(1)
        say(f"{how}: {view(how)}; in front: {front()}")
        words = shown()
        result(f"{how}: shows the files of the own folder", "Aufsatz" in words, words)
        picture(f"open-{how}")
    view("root", 1)
    words = shown()
    result("root: the second drive", "Arbeitsblatt" in words, words)


@step("The drawer: drives beside the tablet's storage")
def _():
    view()
    tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    words = shown()
    result("both drives and the tablet's storage", all(it in words for it in ("Eigener Ordner", "Schule", "Downloads")), words)
    picture("drawer")
    back()


@step("Menus")
def _():
    view()
    say("menu of a folder: " + more())
    picture("menu-folder")
    back()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    say("toolbar for a file: " + shown(40))
    say("menu of a file: " + more())
    picture("menu-file")
    back(2)


@step("New folder")
def _():
    view()
    more()
    tap("New folder")
    shell("input text Chemie")
    time.sleep(1)
    tap("OK|Create|Save")
    result("a new folder on the drive", until(lambda: "Chemie" in files_in(share), 15), files_in(share))


@step("Rename")
def _():
    view()
    tap(r"Zweites(\.txt)?", "text", hold=True)
    more()
    tap("Rename")
    shell("input keyevent KEYCODE_MOVE_HOME; input text Neu")
    time.sleep(1)
    picture("rename")
    tap("OK|Rename|Save")
    result("renamed on the drive", until(lambda: any(it.startswith("Neu") for it in files_in(share)), 15), files_in(share))


def to(entry, folder):
    """In the picker for the destination."""
    say("destination: " + shown(40))
    tap(folder)
    picture("destination-" + entry)
    tap("COPY|Copy|MOVE|Move|Copy here|Move here|SELECT|Select|USE THIS FOLDER|Use this folder")


@step("Copy")
def _():
    view()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    more()
    tap("Copy to.*")
    to("copy", "Physik")
    result("copied on the drive", until(lambda: "Aufsatz.txt" in files_in(share / "Physik"), 30), files_in(share / "Physik"))
    result("with its contents", until(lambda: content(share / "Physik/Aufsatz.txt") == "vom Laptop\n", 20), content(share / "Physik/Aufsatz.txt"))


@step("Move")
def _():
    view()
    tap(r"Drittes(\.txt)?", "text", hold=True)
    more()
    tap("Move to.*")
    to("move", "Physik")
    result("moved on the drive", until(lambda: "Drittes.txt" in files_in(share / "Physik") and "Drittes.txt" not in files_in(share), 30),
           (files_in(share), files_in(share / "Physik")))
    result("with its contents", until(lambda: content(share / "Physik/Drittes.txt") == "drei\n", 20), content(share / "Physik/Drittes.txt"))


@step("From the drive to the tablet")
def _():
    view()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    more()
    tap("Copy to.*")
    tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    tap("Downloads")
    tap("COPY|Copy|Copy here|SELECT|USE THIS FOLDER|Use this folder")
    result("copied to the tablet", until(lambda: "Aufsatz" in shell("ls /sdcard/Download"), 20), shell("ls /sdcard/Download"))


@step("Several at once, delete")
def _():
    subprocess.run(["sudo", "sh", "-c", f"for i in 1 2 3; do echo $i > {share}/weg$i.txt; done; chown mia {share}/weg*"], check=True)
    view()
    tap(r"weg1(\.txt)?", "text", hold=True)
    tap(r"weg2(\.txt)?", "text")
    tap(r"weg3(\.txt)?", "text")
    say("several: " + shown(40))
    picture("several")
    tap("Delete", "desc,text")
    say("question: " + shown(20))
    tap("OK|Delete|DELETE")
    result("three deleted on the drive", until(lambda: not [it for it in files_in(share) if it.startswith("weg")], 20), files_in(share))


@step("Search")
def _():
    view()
    tap("Search.*", "desc,text")
    shell("input text Versuch; input keyevent ENTER")
    time.sleep(4)
    words = shown()
    result("finds a file in a folder of the drive", "Versuch.txt" in words, words)
    picture("search")
    back(2)


@step("Read-only drive")
def _():
    view("root", 1)
    say("menu there: " + more())
    if find("New folder", seconds=2):
        tap("New folder")
        shell("input text Verboten")
        tap("OK|Create|Save")
        time.sleep(2)
        say("after the try: " + shown(20))
        picture("read-only")
        result("nothing written", "Verboten" not in files_in(school), files_in(school))


@step("Open a file")
def _():
    view()
    tap(r"Aufsatz(\.txt)?", "text")
    time.sleep(3)
    say(f"in front: {front()}; {shown(20)}")
    picture("open-file")
    back(2)


@step("Ways out")
def _():
    # Long press on a place of another app leads to its page in Android's settings.
    view()
    tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    words = nodes()
    names = [n["text"] for n in words if n["id"] in ("title", "android:title") or n["id"].endswith("title")]
    say(f"places: {names}")
    for name in names:
        try:
            tap(re.escape(name), "text", hold=True, seconds=3)
        except LookupError:
            view()
            tap("Show roots|Open navigation drawer|Navigation.*", "desc")
            continue
        time.sleep(5)      # the accessibility service is back and may lead away
        say(f"held {name!r}: in front {front()}")
        if "documentsui" not in front():
            picture("way-out-" + re.sub(r"\W+", "-", name)[:20])
            view()
            tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    view()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    tap("Share", "desc,text")
    time.sleep(3)
    say(f"share: {front()}; {shown(50)}")
    picture("share")
    back(2)
    view("local")
    say(f"storage of the tablet: {front()}; {shown(50)}; menu: {more()}")
    picture("local")
    back(2)
    # An app as a file: may a pupil install it?
    adb("push", os.environ["GUPPY_APK"], "/sdcard/Download/fremd.apk")
    shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/fremd.apk")
    view("local")
    tap("Download")
    tap("fremd.apk", "text")
    time.sleep(4)
    say(f"an app file: {front()}; {shown(20)}")
    picture("apk")
    result("nobody installs it", "packageinstaller" not in front().lower() or "allow" in shown(20).lower(), front())
    back(2)


@step("Lock page")
def _():
    view()
    hook("lock")
    time.sleep(3)
    result("the lock page covers it", "documentsui" not in front(), front())
    view()
    result("and it does not come in front of the lock page", "documentsui" not in front(), front())
    picture("locked")
    hook("unlock")
    time.sleep(2)
    say(f"afterwards: {front()}")


@step("Kiosk without the file app")
def _():
    view()
    hook("kiosk", "--es", "package", "com.android.chrome")
    time.sleep(4)
    say(f"in front after the kiosk began: {front()}")
    result("the kiosk closes it", "documentsui" not in front(), front())
    view()
    result("and it does not open again", "documentsui" not in front(), front())
    picture("kiosk")
    hook("kiosk_end")
    time.sleep(3)


@step("Block of the drives")
def _():
    view()
    hook("block_drives")
    time.sleep(3)
    words = shown()
    result("the files are gone from the open window", "Aufsatz" not in words, words)
    picture("blocked")
    tap(r"Physik", "text", seconds=2)
    say("opening a folder: " + shown(20))
    hook("block_drives", "--ez", "on", "false")


@step("Sign-out")
def _():
    say("sign-in " + sign_in())
    view()
    result("there again", "Aufsatz" in shown())
    say("sign-out " + (hook("sign_out") or "ok"))
    time.sleep(4)
    words = shown()
    result("the files are gone from the open window", "Aufsatz" not in words, words)
    picture("signed-out")
    shell("input keyevent HOME; input keyevent APP_SWITCH")
    time.sleep(3)
    say("recent apps: " + shown(20))
    picture("recents")
    shell("input keyevent HOME")


@step("Reset")
def _():
    say("sign-in " + sign_in())
    view()
    hook("reset")
    until(lambda: '"resetting":false' in hook("state"), 90)
    time.sleep(3)
    say(f"in front: {front()}; roots: " + shell(f"content query --uri content://{APP}.files/root")[:200])


@step("Our own page")
def _():
    say("sign-in " + sign_in())
    shell(f"am start -n {APP}/.FilesActivity")
    time.sleep(5)
    say(f"{front()}; {shown(40)}")
    picture("own-page")


say("\n== Android's messages")
say("\n".join(it for it in adb("logcat", "-d", "-s", "Guppy:*", "AndroidRuntime:E", timeout=120).splitlines() if "GuppyE2e" not in it)[-5000:])
pid = work / "samba/pid/smbd.pid"
subprocess.run(["sudo", "sh", "-c", f"kill $(cat {pid})"], check=False)
