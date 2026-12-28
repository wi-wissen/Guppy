#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The original school server of Goldfish OS and Samba on this computer, and the app on an emulator.

    GOLDFISH_OS=../goldfish-os school.py        (after qr.sh: needs a tablet that is set up, build type e2e or debug)

Prints "ok" and "FAIL" lines as run.sh does. The emulator sees this computer as 10.0.2.2. mDNS does not get through,
so the tablet is paired by hand, as in "Geräte-Einrichtung". Needs openssl, ssh-keygen, samba, and sudo for Samba's port.
"""
import json
import os
import pathlib
import re
import shlex
import subprocess
import sys
import tempfile
import time
import urllib.parse

APP = "io.github.wi_wissen.goldfish"
HOST = "10.0.2.2"
HERE = pathlib.Path(__file__).resolve().parent
GOLDFISH = pathlib.Path(os.environ["GOLDFISH_OS"]).resolve()
work = pathlib.Path(tempfile.mkdtemp(prefix="guppy-school-"))
work.chmod(0o755)
# yescrypt, as Goldfish OS writes it, for the password "geheim".
YESCRYPT = "$y$j9T$F5Jx5fExrKuPp53xLKQ..1$iLMagHjBvrahXhlULvb9yW5faxBRfc3sREKM24WCe2C"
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
    return own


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
        subprocess.run(["sudo", "kill", pid.read_text().strip()], check=False)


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
    # Nobody asks the app anything here: an alarm has to bring it back.
    check(f"{kind}: after a crash Guppy comes back", until(lambda: not settings_shown() and shell(f"pidof {APP}").strip(), 60), in_front())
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


def crashes(times):
    shell(f"settings put secure enabled_accessibility_services {SERVICE}; settings put secure accessibility_enabled 1")
    time.sleep(5)
    for at in range(times):
        shell("input keyevent HOME")
        time.sleep(2)
        if sign_in(teacher) != "ok" or not opens(f"crash {at}"):
            continue
        shell("logcat -c")
        shell(f"kill -9 $(pidof {APP})")
        began, seen, stayed = time.monotonic(), [], None
        while time.monotonic() - began < 30:
            front = in_front()  # empty while USB debugging is closed after the start
            now = settings_shown() if "ResumedActivity" in front else None
            if not seen or seen[-1][1] != now:
                seen.append((round(time.monotonic() - began, 1), now))
            time.sleep(0.2)
        reconnected()
        check(f"crash {at}: the settings are gone after 30 s", not settings_shown(), in_front())
        print("note ", at, seen, flush=True)
        if True:
            print(shell("logcat -b main,events,system -d -v time | grep -E 'Guppy *\\(|Guppy  *:|wm_(set_resumed|on_resume|resume|create|new_intent|finish|restart|add_to_stopping|pause)|am_proc|am_crash|am_wtf|START u0|ActivityTaskManager|background' | cut -c7-240 | head -90"), flush=True)
        shell("input keyevent HOME")
        time.sleep(1)
        hook("E2eReceiver", "sign_out")
        emptied()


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
    answer = server("pair", address=HOST, password=ready["admin_password"])
    if not check("pairs with the server's admin password", answer.get("name") == "r12-01" and not answer.get("problem"), answer):
        return
    listed = (folder / "state/devices.json").read_text()
    check("is in the server's list of devices", "qr-03" in listed and "Guppy" in listed, listed)

    # Settings
    before = hook("E2eServerReceiver", "admin", password="e2e-password")
    check("the admin password of the setup counts", before == "Ok", before)
    (folder / "config/desktop.json").write_text('{"version": 1, "bookmarks": [{"title": "Schülerzeitung", "url": "https://example.org/"}]}')
    (folder / "shadow").write_text(f"admin:{YESCRYPT}:1:0:99999:7:::\n")
    (folder / "state/settings.json").write_text('{"distribute": true, "updates": {"updates": "stable", "rooms": {"qr": "testing"}}}')
    hook("E2eServerReceiver", "run")
    if not reconnected():
        return
    answer = server("state")
    check("takes the settings over", answer.get("bookmarks") == "Schülerzeitung" and answer.get("school_key") is True, answer)
    check("and the update channel of its room", answer.get("channel") == "testing", answer)
    new, old = (hook("E2eServerReceiver", "admin", password=it) for it in ("geheim", "e2e-password"))
    check("the server's admin password counts now, not the old one", (new, old) == ("Ok", "Wrong"), (new, old))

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

    if os.environ.get("GUPPY_CRASHES"):
        return crashes(int(os.environ["GUPPY_CRASHES"]))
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
