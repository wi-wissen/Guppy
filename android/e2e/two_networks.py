#!/usr/bin/env python3
"""A tablet with two networks: the school's without internet, and one with internet, which Android prefers. First as a
teacher tablet with a device of Goldfish OS, then as a pupil's with a network drive, also while the internet is blocked.
Device and drive are only in the network of the school.

    GUPPY_APK      the test build
    GOLDFISH_OS    a checkout of goldfish-os
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator in the networks of two_networks.sh.
"""
import os
import re
import subprocess
import sys
import tempfile
import time

from tablet import APP, OUT, Teacher, adb, check, end, give_up, hook, on_top, reset_done, said, say, school_key, sees, set_up, shell, shot, tap, until

HERE = os.path.dirname(os.path.abspath(__file__))
SCHOOL = "192.168.77."


def in_school():
    return SCHOOL in shell("ip -4 -o addr show dev eth0")


def join():
    """Android 11 gets an address. Android 16 always takes its own there, so this one is added, with the way as netd would."""
    if until(in_school, 15):
        return
    index = shell("cat /sys/class/net/eth0/ifindex").strip()
    print("      " + shell(f"ip address add {SCHOOL}60/24 broadcast + dev eth0; "
                           f"ip route add {SCHOOL}0/24 dev eth0 src {SCHOOL}60 table {1000 + int(index)}; ip route show table all | grep {SCHOOL}"))


def networks():
    return shell("ip -4 -o addr show; dumpsys connectivity | grep -m1 'Active default network'; "
                 "dumpsys connectivity | grep -oE 'NetworkAgentInfo.*|InterfaceName: [a-z0-9]*' | cut -c1-260 | head -12; ip rule | head -40; "
                 f"logcat -d -v time --pid=$(pidof {APP}) | grep -iE 'mdns|classroom|r900|Guppy' | tail -30")


folder = tempfile.mkdtemp()
key = school_key(folder)

say("A pupil device of Goldfish OS")
with open(f"{OUT}/device.log", "w", encoding="utf-8") as log:
    subprocess.Popen(["sudo", "-n", "GUPPY_SCREEN=1", "GUPPY_PYTHON=/usr/bin/python3",
                      f"{HERE}/../classroom/src/test/goldfish/device.sh", os.environ["GOLDFISH_OS"], key, OUT],
                     stdin=subprocess.DEVNULL, stdout=log, stderr=log)
device = None
for _ in range(20):
    time.sleep(3)
    device = Teacher(key, "r900-07")
    if until(lambda: device.state, 5):
        break
    device.close()
if not check("it is there", device.state):
    give_up("the device", open(f"{OUT}/device.log", encoding="utf-8").read()[-1500:])

say("Setup as a teacher tablet")
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({
    "device.json": {"room": "r900", "number": "99", "role": "teacher"},
    "admin.json": {"password": "e2e-password"},
    "classroom.json": {"private_key": private},
}, os.environ["GUPPY_APK"])
until(reset_done, 60)
print("      " + shell("locksettings set-pin 2580").strip())
join()
check("the tablet is in the network of the school", in_school(), networks())
check("and in one with internet, which Android prefers",
      until(lambda: re.search(r"Active default network: \d+", shell("dumpsys connectivity")) and "10.0.2." in shell("ip -4 -o addr show dev wlan0")
            and " 0% packet loss" not in shell("ping -c1 -W2 192.168.77.1"), 60), networks())
print(networks())

say("The classroom")
shell("am start -a android.settings.SETTINGS")
until(lambda: on_top("settings"))
time.sleep(3)
shell("input keyevent HOME")
until(lambda: on_top("HomeActivity"))
tap("Classroom")
check("the device has a tile", sees("r900-07", seconds=40), said())
tap("Screens")
if not check("a command reaches it", device.becomes("locked", True, 40), (device.state, said())):
    print(networks())
shot("two-networks")
log = subprocess.run(["grep", "Connection from", f"{OUT}/goldfish-sshd.log"], stdout=subprocess.PIPE, text=True).stdout
check("through the network of the school", f"Connection from {SCHOOL}" in log, log)

say("A pupil tablet with a network drive")
hook("remove")
time.sleep(3)
print("      " + shell("locksettings clear --old 2580").strip()[:100])
set_up({
    "device.json": {"room": "r900", "number": "08"},
    "admin.json": {"password": "e2e-password"},
    "classroom.json": {"private_key": private},
    "netdrives.json": {"services": [{"name": "E2E", "drives": [{"name": "E2E", "url": f"dav://{SCHOOL}1:8765/", "personal": True}]}]},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180))
join()


def drive():
    """files.py is a server and the checks of a drive in one."""
    done = subprocess.run([sys.executable, f"{HERE}/files.py"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=300).stdout
    bad = [line for line in done.splitlines() if line.startswith("FAIL") or "Error" in line]
    return done.count("\nok  ") > 10 and not bad, done[-1500:]


def reaches_internet():
    """As an ordinary user: the block does not hold for root. 3003 is the group "inet"."""
    return "HTTP" in shell("(printf 'GET / HTTP/1.0\\r\\n\\r\\n'; sleep 3) | timeout 8 su 2000,2000,3003 toybox nc -w 3 1.1.1.1 80 | head -c 4")


check("the internet is there", until(reaches_internet, 20))
good, said_there = drive()
check("the drive works", good, said_there + networks())
adb("forward", "tcp:47101", "tcp:47100")
teacher = Teacher(key, "r900-08", port=47101)
check("a teacher is there", until(lambda: teacher.state, 20))
teacher.send(cmd="internet", on=True)
if check("the internet is blocked", teacher.becomes("internet", True, 30), teacher.state):
    check("really", not reaches_internet())
    good, said_there = drive()
    check("the drive works all the same", good, said_there + networks())
    # Without the preferred network Android uses the other one. Nothing may slip through on the way.
    shell("svc wifi disable")
    check("still blocked with the other network alone", until(lambda: "wlan0" not in shell("ip -4 -o addr show"), 20)
          and not reaches_internet() and teacher.state.get("internet"), teacher.state)
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-800:])
end()
