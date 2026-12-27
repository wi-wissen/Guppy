#!/usr/bin/env python3
"""A teacher tablet with two networks: the school's without internet, and one with internet, which Android prefers. A
device of Goldfish OS is only in the network of the school.

    GUPPY_APK      the test build
    GOLDFISH_OS    a checkout of goldfish-os
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator in the networks of two_networks.sh.
"""
import os
import re
import subprocess
import tempfile
import time

from tablet import APP, OUT, Teacher, check, end, give_up, on_top, reset_done, said, say, school_key, sees, set_up, shell, shot, tap, until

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
shell("input keyevent HOME")
until(lambda: on_top("HomeActivity"))
tap("Classroom")
check("the device has a tile", sees("r900-07", seconds=40), said())
tap("Screens")
if not check("a command reaches it", device.becomes("locked", True, 40), (device.state, said())):
    print(networks())
shot("two-networks")
print(shell("for mark in 0 0x64 0x65 0x50064 0x50065; do ip route get 192.168.77.1 mark $mark; done 2>&1; toybox nc -w2 192.168.77.1 47100 </dev/null 2>&1 | head -c 60"))
print(subprocess.run(f"sudo iptables -L OUTPUT -v -n; grep 'Connection from' {OUT}/goldfish-sshd.log", shell=True, stdout=subprocess.PIPE, text=True).stdout)
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-800:])
end()
