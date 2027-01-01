#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The original school server of Goldfish OS and Samba on this computer, and the app on an emulator.

    GOLDFISH_OS=../goldfish-os school.py        (after qr.sh: needs a tablet that is set up, build type e2e or debug)

Prints "ok" and "FAIL" lines as run.sh does. The emulator sees this computer as 10.0.2.2. mDNS does not get through,
so the tablet is paired by hand, as in "Geräte-Einrichtung". Needs openssl, ssh-keygen, samba, and sudo for Samba's port.
"""
import http.client
import json
import os
import pathlib
import re
import shlex
import socket
import ssl
import subprocess
import sys
import tempfile
import time
import urllib.parse

from tablet import Teacher

APP = "io.github.wi_wissen.goldfish"
HOST = "10.0.2.2"
HERE = pathlib.Path(__file__).resolve().parent
GOLDFISH = pathlib.Path(os.environ["GOLDFISH_OS"]).resolve()
work = pathlib.Path(tempfile.mkdtemp(prefix="guppy-school-"))
work.chmod(0o755)
# yescrypt, as Goldfish OS writes it, for the password "geheim-für-alle".
YESCRYPT = "$y$j9T$F5Jx5fExrKuPp53xLKQ..1$4D7quCrPOxdI.2Bu2th4xfmTV82Me8DFa2kVxNW4Xn2"
failed = 0


def check(name, good, detail=""):
    global failed
    failed += not good
    print(f"ok    {name}" if good else f"FAIL  {name}\n      {str(detail)[:2500]}", flush=True)
    return good


def adb(*args, timeout=90, **more):
    try:
        done = subprocess.run(["adb", *args], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout, **more)
    except subprocess.TimeoutExpired:
        return "(adb does not answer)"
    return done.stdout.decode(errors="replace").replace("\r", "")


def hook(receiver, command, **extras):
    words = ["am", "broadcast", "-n", f"{APP}/.{receiver}", "--es", "do", command]
    for name, value in extras.items():
        words += ["--es", name, value]
    text = adb("shell", " ".join(map(shlex.quote, words)))
    return text[text.index('data="') + 6:text.rindex('"')] if 'data="' in text else text


def emptied():
    """The reset after the sign-out has ended, so that the next one can sign in."""
    end = time.monotonic() + 150
    while time.monotonic() < end:
        time.sleep(2)
        try:
            now = json.loads(hook("E2eReceiver", "state"))
        except ValueError:
            continue
        if not now["resetting"] and now["reset_boot"] == now["boot"]:
            return True
    return False


def server(command, **extras):
    text = hook("E2eServerReceiver", command, **extras)
    try:
        return json.loads(text)
    except ValueError:
        return {"answer": text}


def reconnected():
    """New rules lock USB debugging again; the test build opens it after some seconds."""
    for _ in range(4):
        end = time.monotonic() + 25
        while time.monotonic() < end:
            if re.search(r'"usb_opened":[1-9]', hook("E2eReceiver", "state")):
                return True
            time.sleep(2)
        adb("kill-server")  # it keeps the dead connection
        adb("start-server")
    return check("the emulator answers again", False, adb("devices"))


# --- The two servers

def samba(user, password):
    """The share of one person, with the password of the school server, as goldfish-server keeps it."""
    own = work / f"samba-{user}"
    for name in ("private", "lock", "state", "cache", "pid", "ncalrpc", "home", "schule"):
        (own / name).mkdir(parents=True)
    (own / "home/Aufsatz.txt").write_text("vom Laptop\n")
    (own / "home/.goldfish.json").write_text('{"style": "dark", "wallpaper": "beach"}')
    (own / "smb.conf").write_text(f"""[global]
workgroup = SCHULE
server role = standalone server
smb ports = 445
bind interfaces only = yes
interfaces = lo
disable netbios = yes
server min protocol = SMB2_10
private dir = {own}/private
lock directory = {own}/lock
state directory = {own}/state
cache directory = {own}/cache
pid directory = {own}/pid
ncalrpc dir = {own}/ncalrpc
log file = {own}/smbd.log
username map = {own}/users
load printers = no
[{user}]
path = {own}/home
valid users = guppye2e
read only = no
[schule]
path = {own}/schule
valid users = guppye2e
read only = yes
""")
    (own / "users").write_text(f"guppye2e = {user}\n")
    subprocess.run(["sudo", "sh", "-c", "id guppye2e >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin guppye2e"], check=True)
    subprocess.run(["sudo", "chown", "root:root", *(str(own / it) for it in ("private", "lock", "state", "cache", "pid", "ncalrpc"))], check=True)
    subprocess.run(["sudo", "chown", "-R", "guppye2e", str(own / "home"), str(own / "schule")], check=True)
    subprocess.run(["sudo", "smbpasswd", "-c", str(own / "smb.conf"), "-s", "-a", "guppye2e"], input=f"{password}\n{password}\n".encode(),
                   stdout=subprocess.DEVNULL, check=True)
    subprocess.run(["sudo", "smbd", "-D", "-s", str(own / "smb.conf")], check=True)
    for _ in range(300):  # it goes to the background before it answers
        try:
            socket.create_connection(("127.0.0.1", 445), 1).close()
            return own
        except OSError:
            time.sleep(0.1)
    raise SystemExit(f"the file server does not answer: {own}")


key = work / "school"
subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "test", "-f", str(key)], check=True)
folder = work / "server"
folder.mkdir()
log = open(work / "server.log", "wb")
school = subprocess.Popen(
    [os.environ.get("GUPPY_PYTHON", sys.executable), str(HERE.parent / "server/src/test/python/school_server.py"), str(GOLDFISH), str(folder),
     "127.0.0.1", "", str(key), "r12-01"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=log)
ready = json.loads(school.stdout.readline())
teacher, pupil = ready["people"]["dora"], ready["people"]["ben"]
drive = samba(teacher["username"], teacher["password"])


def stop_samba(of=None):
    pid = (of or drive) / "pid/smbd.pid"
    if pid.exists():
        number = pid.read_text().strip()
        subprocess.run(["sudo", "kill", number], check=False)
        for _ in range(300):  # or the next one finds its port taken
            if subprocess.run(["ps", "-o", "stat=", "-p", number], capture_output=True, text=True, check=False).stdout.strip()[:1] in ("", "Z"):
                return
            time.sleep(0.1)
        raise SystemExit("the file server does not end")


# --- The page for the choice of a projector (docs/MIRACAST.md)

SERVICE = f"{APP}/{APP}.capture.GuppyAccessibilityService"


def shell(command, timeout=90):
    return adb("shell", command, timeout=timeout)


def in_front():
    return next((it.strip() for it in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in it), "")


def settings_shown():
    return "com.android.settings" in in_front() and "ActionDisabledByAdminDialog" not in in_front()


def until(condition, seconds):
    end = time.monotonic() + seconds
    while not condition():
        if time.monotonic() > end:
            return False
        time.sleep(1)
    return True


def closed(when):
    """Neither in front nor to be opened, by this page or by the first one."""
    good = check(f"{when}: the settings are not in front", until(lambda: not settings_shown(), 20), in_front())
    for action in ("CAST_SETTINGS", "SETTINGS"):
        shell(f"am start -a android.settings.{action}")
        time.sleep(1)
        good = check(f"{when}: {action} stays closed", until(lambda: not settings_shown(), 10), in_front()) and good
        time.sleep(1)
        good = good and not settings_shown()
        shell("input keyevent HOME")
        time.sleep(1)
    return good


def sign_in(person):
    return hook("E2eReceiver", "sign_in", user=person["username"], password=person["password"])


def opens(when):
    """The page is open, and past the first moments, in which the start screen does not count yet."""
    # After a lost sign-in only Guppy is open, and Android needs a moment to end that.
    until(lambda: '"lock_task":0' in hook("E2eReceiver", "state"), 15)
    answer = hook("E2eReceiver", "projector")
    good = check(f"{when}: the page for the projector opens", answer == "READY true" and until(settings_shown, 15), (answer, in_front()))
    time.sleep(4)
    return check(f"{when}: and stays", settings_shown(), in_front()) and good


def projector(service):
    """A teacher is signed in. Without the service only where Android can suspend the settings: later versions have them open then."""
    kind = "with the service" if service else "without the service"
    if service:
        shell(f"settings put secure enabled_accessibility_services {SERVICE}; settings put secure accessibility_enabled 1")
    else:
        shell("settings delete secure enabled_accessibility_services")
    time.sleep(5)
    shell("input keyevent HOME")
    if opens(kind):
        shell("input keyevent HOME")
        time.sleep(2)
        closed(f"{kind}, start screen")
    opens(kind)
    hook("E2eReceiver", "lock")
    time.sleep(2)
    hook("E2eReceiver", "unlock")
    closed(f"{kind}, lock page")
    opens(kind)
    shell("input keyevent SLEEP")
    time.sleep(3)
    shell("input keyevent WAKEUP; wm dismiss-keyguard")
    closed(f"{kind}, screen off")
    opens(kind)
    shell(f"kill -9 $(pidof {APP})")
    # Nobody asks the app anything here: an alarm has to bring it back. For some seconds after its start adb is closed and says nothing.
    check(f"{kind}: after a crash Guppy comes back", until(lambda: "ResumedActivity" in in_front() and not settings_shown() and shell(f"pidof {APP}").strip(), 60), in_front())
    reconnected()
    closed(f"{kind}, crash")
    check(f"{kind}: nobody is a teacher after a crash", hook("E2eReceiver", "projector") == "READY false")
    closed(f"{kind}, crash, once more")
    check(f"{kind}: the same teacher signs in again", sign_in(teacher) == "ok")
    opens(kind)
    answer = hook("E2eReceiver", "sign_out")
    check(f"{kind}: closed as soon as the teacher has signed out", answer == "ok" and until(lambda: not settings_shown(), 5), (answer, in_front()))
    check(f"{kind}: and the tablet is emptied", emptied(), hook("E2eReceiver", "state"))
    closed(f"{kind}, after the sign-out")
    check(f"{kind}: nobody opens it now", hook("E2eReceiver", "projector") == "READY false")


def projector_restart():
    check("a teacher signs in once more", sign_in(teacher) == "ok")
    opens("before a restart")
    adb("reboot")
    time.sleep(15)
    adb("wait-for-device", timeout=300)
    until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240)
    reconnected()
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    check("the tablet is emptied after the restart", emptied(), hook("E2eReceiver", "state"))
    closed("after a restart")
    check("after a restart nobody opens it", hook("E2eReceiver", "projector") == "READY false")


# --- The classroom: a certificate from the school server, or one of the tablet's own

LESSONS, EVERYTHING = "Ok(right=ADMIN)", "Ok(right=MAIN)"


def public(file):
    return " ".join(pathlib.Path(f"{file}.pub").read_text().split()[:2])


def lets_in(name, by=None):
    """A teacher's computer with the school's key gets in, and the tablet proves this name to it with its certificate."""
    adb("forward", "tcp:47100", "tcp:47100")
    computer = Teacher(str(by or key), name)
    try:
        until(lambda: computer.state or computer.process.poll() is not None, 20)
        return bool(computer.state)
    finally:
        computer.close()


def leads(name, by=None):
    """The same, as soon as the tablet has begun anew."""
    return until(lambda: lets_in(name, by), 30)


def settle(command, **extras):
    """What a person does in "Geräte-Einrichtung", until the school server has answered too."""
    server(command, **extras)
    reconnected()
    answer = server("run")
    reconnected()
    return answer


def another_device(name):
    """Somebody else at the school server has this name."""
    unchecked = ssl.create_default_context()
    unchecked.check_hostname, unchecked.verify_mode = False, ssl.CERT_NONE

    def ask(path, body, token=None):
        connection = http.client.HTTPSConnection("127.0.0.1", 47110, timeout=30, context=unchecked)
        connection.request("POST", path, json.dumps(body), {"Content-Type": "application/json", **({"Authorization": f"Bearer {token}"} if token else {})})
        answer = connection.getresponse()
        return answer.status, json.loads(answer.read())
    status, answer = ask("/v1/pair", {"password": ready["main_password"], "device_id": "twin", "name": name})
    room, number = name.split("-")
    return status == 200 and ask("/v1/report", {"device_id": "twin", "name": name, "room": room, "number": number}, answer["token"])[0] == 200


def new_school_key(name):
    """A key for the school, and the classroom.json of a setup with it."""
    file = work / name
    subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "test", "-f", str(file)], check=True)
    (work / f"{name}.json").write_text(json.dumps({"version": 1, "private_key": file.read_text()}))
    return file


def classroom():
    print("\n== The classroom", flush=True)
    answer = server("state")
    check("the school server has signed a certificate, the tablet has no private key",
          (answer.get("certificate"), answer.get("private_key"), answer.get("refused")) == (True, False, None), answer)
    check("a teacher's computer finds it under its name", leads("qr-03"), answer)
    check("and not under another one", not lets_in("qr-04"))

    answer = settle("rename", room="qr", number="04")
    check("renamed: a new certificate comes by itself", answer.get("certificate") is True and leads("qr-04"), answer)

    check("another device takes a name", another_device("qr-05"))
    answer = settle("rename", room="qr", number="05")
    check("a name that another device has is refused, and the tablet says why",
          (answer.get("certificate"), answer.get("refused")) == (False, "NAME_TAKEN"), answer)
    check("so no teacher sees it", not lets_in("qr-05"))
    answer = settle("rename", room="qr", number="03")
    check("with a name of its own it is back", (answer.get("certificate"), answer.get("refused")) == (True, None) and leads("qr-03"), answer)

    # As a fixed teacher tablet: the key of the server, locked with its admin password by OpenSSH, opens on Android.
    answer = settle("rename", room="qr", number="03", role="teacher")
    check("a teacher tablet has the key locked only", (answer.get("locked_key"), answer.get("private_key")) == (True, False), answer)
    began = time.monotonic()
    said = [hook("E2eServerReceiver", "unlock", password=it) for it in (ready["main_password"], ready["admin_password"])]
    check("the admin password opens it, no other one", said == ["Wrong", LESSONS], said)
    print(f"note  two tries took {time.monotonic() - began:.1f} s", flush=True)
    answer = settle("run")
    check("and it stays open", answer.get("private_key") is True, answer)
    answer = settle("rename", room="qr", number="03", role="pupil")
    check("a pupil tablet gives the private key away again", (answer.get("private_key"), answer.get("certificate")) == (False, True) and leads("qr-03"), answer)

    # The school makes a new key.
    second = new_school_key("second")
    (folder / "config/classroom.json").write_text(json.dumps({"version": 1, "school_public_key": public(second), "private_key": second.read_text()}))
    answer = settle("run")
    check("a new school key: a new certificate", answer.get("school_key") == public(second) and answer.get("certificate") is True and leads("qr-03", second), answer)
    check("and the old key opens nothing", not lets_in("qr-03"))

    # Without a school server.
    server("unpair")
    answer = settle("rename", room="qr", number="06")
    check("without a school server a new name has no certificate", answer.get("certificate") is False and not lets_in("qr-06", second), answer)
    for file, wanted in ((key, "refused"), (second, "ok")):
        if file == key:
            (work / "school.json").write_text(json.dumps({"version": 1, "private_key": key.read_text()}))
        adb("push", str(work / f"{file.name}.json"), "/data/local/tmp/classroom.json")
        adb("shell", f"cp /data/local/tmp/classroom.json /data/data/{APP}/cache/classroom.json; chmod 644 /data/data/{APP}/cache/classroom.json")
        hook("E2eServerReceiver", "key", file=f"/data/data/{APP}/cache/classroom.json")
        reconnected()
        said = hook("E2eServerReceiver", "key_said")
        check(f"classroom.json with the {'old' if file == key else 'right'} key once more: {wanted}", said == wanted, said)
    answer = server("state")
    check("the tablet signs once itself and forgets the private key",
          (answer.get("certificate"), answer.get("private_key")) == (True, False) and leads("qr-06", second), answer)

    # Back to the school server for everything that follows.
    server("pair", address=HOST, password=ready["main_password"])
    reconnected()
    answer = settle("rename", room="qr", number="03")
    return check("connected again", answer.get("name") == "r12-01" and answer.get("certificate") is True, answer)


def finish():
    school.stdin.close()
    school.wait(20)
    stop_samba()


def tests():
    if '"finished":true' not in hook("E2eReceiver", "state"):
        reconnected()
    if not check("the tablet is set up", '"finished":true' in hook("E2eReceiver", "state"), hook("E2eReceiver", "state")):
        return

    # Pairing by hand
    code = hook("E2eServerReceiver", "code", address=HOST)
    check("shows the code of the server's certificate", code == ready["code"], code)
    answer = hook("E2eServerReceiver", "pair", address=HOST, password="wrong")
    check("a wrong password does not pair", answer == "problem WRONG_PASSWORD", answer)
    answer = hook("E2eServerReceiver", "pair", address=HOST, password=ready["admin_password"])
    check("the admin password of the server does not either", answer == "problem WRONG_PASSWORD", answer)
    answer = server("pair", address=HOST, password=ready["main_password"])
    if not check("pairs with the server's main password", answer.get("name") == "r12-01" and not answer.get("problem"), answer):
        return
    listed = (folder / "state/devices.json").read_text()
    check("is in the server's list of devices", "qr-03" in listed and "Guppy" in listed, listed)

    # Settings
    def opens_with(*passwords):
        return [hook("E2eServerReceiver", "admin", password=it) for it in passwords]
    before = opens_with("e2e-password", "e2e-main-password")
    check("both passwords of the setup count, each with its right", before == [LESSONS, EVERYTHING], before)
    (folder / "config/desktop.json").write_text('{"version": 1, "bookmarks": [{"title": "Schülerzeitung", "url": "https://example.org/"}]}')
    main = next(it for it in (folder / "shadow").read_text().splitlines() if it.startswith("root:"))
    (folder / "shadow").write_text(f"admin:{YESCRYPT}:1:0:99999:7:::\n{main}\n")
    (folder / "state/settings.json").write_text('{"distribute": true, "updates": {"updates": "stable", "rooms": {"qr": "testing"}}}')
    hook("E2eServerReceiver", "run")
    if not reconnected():
        return
    answer = server("state")
    check("takes the settings over", answer.get("bookmarks") == "Schülerzeitung" and answer.get("school_key") == public(key), answer)
    check("and the update channel of its room", answer.get("channel") == "testing", answer)
    now = opens_with("geheim-für-alle", ready["main_password"], "e2e-password", "e2e-main-password")
    check("the server's two passwords count now, not the old ones", now == [LESSONS, EVERYTHING, "Wrong", "Wrong"], now)
    opens_with("geheim-für-alle")  # the wrong ones are forgotten
    if not classroom():
        return

    # Persons. The school server comes first among the services of "Meine Dateien".
    answer = hook("E2eReceiver", "sign_in", user=teacher["username"], password="wrong")
    check("a wrong password of a person is refused", answer == "drive_sign_in", answer)
    answer = hook("E2eReceiver", "sign_in", user=teacher["username"], password=teacher["password"])
    if check("a teacher signs in", answer == "ok", answer):
        end_of_pass = server("state").get("teacher_until") or 0
        check("may use the classroom until midnight", 0 < end_of_pass - time.time() <= 24 * 3600, end_of_pass)
        roots = adb("shell", f"content query --uri content://{APP}.files/root")
        check("the own drive is in the file dialog", "Row: 0" in roots, roots)
        # The id of the drive changes with every sign-in.
        root = (re.search(r"document_id=([^,\s]*)", roots) or [None, "0:"])[1]
        file = f"content://{APP}.files/document/" + urllib.parse.quote(root + "Aufsatz.txt", safe="")
        text = adb("shell", f"content read --uri '{file}'")
        check("a file opens over SMB", text == "vom Laptop\n", text)
        wrote = adb("shell", f"echo 'vom Tablet' | content write --uri '{file}'")
        end = time.monotonic() + 20
        while time.monotonic() < end and (drive / "home/Aufsatz.txt").read_text() != "vom Tablet\n":
            time.sleep(0.5)
        # If not: was it refused, is it still waiting, or does it stand beside the old one, as after a change by somebody else?
        check("and is stored over SMB", (drive / "home/Aufsatz.txt").read_text() == "vom Tablet\n",
              (wrote, hook("E2eReceiver", "unsaved"), {it.name: it.read_text() for it in (drive / "home").iterdir() if it.is_file()}))
        check("the person's appearance is read", hook("E2eReceiver", "look") == "DARK beach", hook("E2eReceiver", "look"))
        answer = hook("E2eReceiver", "sign_out")
        check("signs out", answer == "ok" and not server("state").get("teacher_until"), answer)
        check("and the tablet is emptied", emptied(), hook("E2eReceiver", "state"))

    old = int(shell("getprop ro.build.version.sdk")) < 35
    print("\n== The page for the choice of a projector", flush=True)
    check("nobody signed in: Guppy does not open it", hook("E2eReceiver", "projector") == "READY false")
    closed("nobody signed in")
    for service in (True, False) if old else (True,):
        if check("a teacher signs in", sign_in(teacher) == "ok"):
            projector(service)
    projector_restart()  # without the service where that is possible
    stop_samba()
    own = samba(pupil["username"], pupil["password"])
    answer = sign_in(pupil)
    if check("a pupil signs in", answer == "ok", answer):
        check("a pupil: Guppy does not open it", hook("E2eReceiver", "projector") == "READY false")
        closed("a pupil")
        hook("E2eReceiver", "sign_out")
        emptied()
    stop_samba(own)
    shell(f"settings put secure enabled_accessibility_services {SERVICE}; settings put secure accessibility_enabled 1")

    # The drives are off, the school server is not.
    print("\n== Without the drives, without the server", flush=True)
    time.sleep(2)
    answer = hook("E2eReceiver", "sign_in", user=teacher["username"], password=teacher["password"])
    check("a teacher hears that the drives do not answer", answer == "signed_in_without_drives", answer)
    check("and may use the classroom all the same", server("state").get("teacher_until"), server("state"))
    hook("E2eReceiver", "sign_out")
    emptied()
    check("signing out ends that too: nobody else may use the classroom", not server("state").get("teacher_until"), server("state"))
    answer = hook("E2eReceiver", "sign_in", user=pupil["username"], password=pupil["password"])
    check("a pupil is not signed in without drives", answer.startswith("drive_"), answer)
    left = adb("shell", f"grep -rlF '{teacher['password']}' /data/data/{APP} /data/user_de/0/{APP} /sdcard 2>/dev/null").strip()
    check("the password is nowhere on the tablet", left == "", left)

    # Without the server
    school.stdin.close()
    school.wait(20)
    answer = server("run")
    check("says that the server is off", answer.get("problem") == "UNREACHABLE", answer)
    check("and keeps its settings", answer.get("bookmarks") == "Schülerzeitung" and answer.get("name") == "r12-01", answer)
    crash = adb("shell", "logcat -d -b crash -v brief")
    check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])


print("\n== School server", flush=True)
try:
    tests()
finally:
    finish()
    out = pathlib.Path(os.environ.get("GUPPY_OUT", work))
    (out / "school-server.log").write_bytes((work / "server.log").read_bytes())
    (out / "logcat-school.txt").write_text(adb("logcat", "-d", timeout=120))
if failed:
    print("".join(f"      > {line}\n" for line in (out / "logcat-school.txt").read_text().splitlines()
                  if any(it in line for it in ("Guppy", "AndroidRuntime", "System.err")))[-6000:])
print(f"\nSchool server: {failed} failed")
sys.exit(1 if failed else 0)
