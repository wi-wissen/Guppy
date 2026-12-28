#!/usr/bin/env python3
"""A trial, not for main: further users of Android beside "Schule". It measures and shows, and judges little."""
import base64
import json
import struct
import zlib
import os
import re
import tempfile
import time

from tablet import APP, adb, boot_count, check, end, root, say, school_key, set_up, shell, until

CHROME = "com.android.chrome"
key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()


def ask(user, command, extras="", receiver="E2eUsersReceiver"):
    text = shell(f"am broadcast --user {user} -n {APP}/.{receiver} --es do {command} {extras}")
    found = re.search(r'result=1, data="(.*)"', text, re.S)
    return found.group(1) if found else "nothing: " + text.strip()[-300:]


def facts(user, command="info", extras=""):
    answer = ask(user, command, extras)
    try:
        return json.loads(answer)
    except ValueError:
        return {"said": answer}


def show(title, answer):
    print(f"note  {title}: {json.dumps(answer) if isinstance(answer, dict) else answer}", flush=True)


def look(name):
    """A small picture in the log."""
    p = Picture()
    wide = 480
    high = wide * p.height // p.width
    rows = b"".join(b"\0" + b"".join(bytes(c >> 4 << 4 for c in p.at(x * p.width // wide, y * p.height // high)) for x in range(wide)) for y in range(high))
    def part(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    png = b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", wide, high, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows, 9)) + part(b"IEND", b"")
    print(f"PICTURE {name} {base64.b64encode(png).decode()}", flush=True)


def current():
    return shell("am get-current-user").strip()


def available():
    return int(re.search(r"MemAvailable:\s+(\d+)", shell("cat /proc/meminfo")).group(1)) // 1024


def front():
    return " ".join(line.strip() for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line)[:300]


def guard():
    return shell("dumpsys window | grep -iE 'mDreamingLockscreen|isKeyguardShowing|mShowingLockscreen|showing=' | head -4").strip().replace("\n", " ; ")


def switch(user, command, extras=""):
    started = time.monotonic()
    show(f"{command} says", ask(0 if command == "switch" else user, command, extras))
    done = until(lambda: current() == str(user if command == "switch" and not extras else 0), 60)
    show("took", f"{time.monotonic() - started:.1f} s, now user {current()}")
    return done


set_up({
    "device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "classroom.json": {"private_key": private},
}, os.environ["GUPPY_APK"])
root()

say("What the tablet can do")
show("users", shell("pm get-max-users; pm list users; getprop fw.max_users; dumpsys user | grep -iE 'max|multi|headless|boot user' | head").replace("\n", " ; "))
show("user 0", facts(0))
show("free memory in MB", available())

say("A second user")
start = time.monotonic()
show("create", ask(0, "create", "--es name 'Frau Mueller'"))
show("took", f"{time.monotonic() - start:.1f} s")
listed = shell("pm list users")
show("users", listed)
found = re.findall(r"UserInfo\{(\d+):Frau", listed)
if not check("Guppy can add a user although adding users is forbidden", found, listed):
    end()
user = int(found[0])
check("and Guppy switches to it", switch(user, "switch"))
until(lambda: "user" in facts(user), 60)
time.sleep(10)
look("users-1-first")
show("in front", front())
show("Guppy there", facts(user))
show("Guppy at home", facts(0))
show("free memory in MB", available())
show("apps there", shell(f"pm list packages --user {user} | wc -l; pm list packages -3 --user {user}").replace("\n", " "))

say("Guppy takes it over")
show("joined", facts(user, "join", f"--es package {CHROME}"))
shell(f"am start --user {user} -a android.intent.action.MAIN -c android.intent.category.HOME")
time.sleep(5)
show("in front", front())
look("users-2-home")
show("lock task", ask(user, "pinned"))
time.sleep(4)
show("lock task now", facts(user).get("lock task now"))
show("in front", front())
shell("input keyevent HOME; am start --user %s -a android.settings.SETTINGS" % user)
time.sleep(3)
show("after home and settings", front())
shell("input keyevent HOME; am task lock stop")

say("The rights that the installer gives over USB")
show("accessibility without them", ask(user, "accessibility"))
show("recording without them", ask(user, "capture"))
shell(f"pm grant --user {user} {APP} android.permission.WRITE_SECURE_SETTINGS")
for op in ("PROJECT_MEDIA", "MANAGE_EXTERNAL_STORAGE"):
    shell(f"cmd appops set --user {user} {APP} {op} allow")
show("accessibility with them", ask(user, "accessibility"))
check("then the service runs there", until(lambda: facts(user).get("service") == "true", 30))
show("Guppy there", facts(user))
show("recording there", ask(user, "capture"))

say("What Guppy at home still can while somebody else is in front")
show("Guppy at home", facts(0))
show("who listens for the teacher", shell("ss -ltnp 2>/dev/null | grep 47100"))
show("recording from home", ask(0, "capture"))
show("lock from home", ask(0, "lock", receiver="E2eReceiver"))
time.sleep(4)
show("in front", front())
look("users-3-locked-from-home")
ask(0, "unlock", receiver="E2eReceiver")

show("home talks to the other", ask(0, "talk"))
show("the other talks to home", ask(user, "talk"))

say("The reset of \"Schule\" beside it")
for whose in (0, user):
    shell(f"mkdir -p /data/user/{whose}/{CHROME}/files; echo x > /data/user/{whose}/{CHROME}/files/marker; mkdir -p /data/media/{whose}/Download; echo x > /data/media/{whose}/Download/marker")
show("reset", ask(0, "reset", receiver="E2eReceiver"))
time.sleep(5)
until(lambda: '"resetting":false' in ask(0, "state", receiver="E2eReceiver").replace("\\", ""), 180)
for whose in (0, user):
    show(f"left of user {whose}", shell(f"ls /data/user/{whose}/{CHROME}/files/marker /data/media/{whose}/Download/marker 2>&1").replace("\n", " ; "))
show("now user", current())
show("in front", front())

say("A password")
show("set", ask(user, "password", "--es password 'geheim12'"))
show("Guppy there", facts(user))
check("Guppy signs it out", switch(user, "logout"))
time.sleep(8)
show("users", shell("pm list users"))
show("in front", front())
show("files of the other user can be read", shell(f"ls /data/user/{user}/{CHROME} 2>&1 | head -3").replace("\n", " ; "))
switch(user, "switch")
time.sleep(8)
show("what asks for the password", guard())
show("in front", front())
look("users-4-password")
shell("input keyevent WAKEUP; input keyevent MENU; sleep 2; input swipe 1280 1400 1280 300 200; sleep 2; input text geheim12; input keyevent ENTER")
time.sleep(8)
look("users-5-after-password")
show("then", guard())
show("in front", front())
show("Guppy there", facts(user))

say("A restart")
boot = boot_count()
adb("reboot")
time.sleep(20)
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240)
until(lambda: "user" in facts(0), 120)
root()
time.sleep(10)
show("user after the restart", current())
show("users", shell("pm list users"))
show("in front", front())
look("users-6-after-restart")
show("Guppy at home", facts(0))
switch(user, "switch")
time.sleep(10)
show("what asks", guard())
look("users-7-password-again")
shell("input keyevent WAKEUP; input keyevent MENU; sleep 2; input swipe 1280 1400 1280 300 200; sleep 2; input text geheim12; input keyevent ENTER")
time.sleep(10)
look("users-8-there-again")
show("in front", front())
show("Guppy there", facts(user))
show("free memory in MB", available())
switch(user, "switch", "--ez main true")

say("Away again, and a tablet that allows none")
show("stop", ask(0, "stop"))
show("remove", ask(0, "remove"))
time.sleep(5)
show("users", shell("pm list users"))
shell("setprop fw.max_users 1")
show("several users", facts(0).get("several users"))
show("create", ask(0, "create", "--es name Nobody"))
end()
