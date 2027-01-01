#!/usr/bin/env python3
"""A tablet with two networks: the school's without internet, and one with internet, which Android prefers. First as a
teacher tablet with a device of Goldfish OS, then as a pupil's with a network drive, also while the internet is blocked.
Device and drive are only in the network of the school.

    GUPPY_APK      the test build
    GOLDFISH_OS    a checkout of goldfish-os
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator in the networks of two_networks.sh.
"""
import http.server
import os
import re
import socket
import subprocess
import sys
import tempfile
import threading
import time

from tablet import APP, OUT, Teacher, adb, build_app, check, end, give_up, hook, on_top, reset_done, said, say, school_key, sees, set_up, shell, shot, tap, until

HERE = os.path.dirname(os.path.abspath(__file__))
SCHOOL = "192.168.77."
OUTSIDE, OUTSIDE6 = "198.51.100.7", "2001:db8:99::7"  # reserved for documentation, and public for the app
AROUND = "io.github.wi_wissen.e2e.around"
website = None


def in_school():
    return SCHOOL in shell("ip -4 -o addr show dev eth0")


def join():
    """Android 11 gets an address. Android 16 always takes its own there, so this one is added, with the way as netd would."""
    if until(in_school, 15):
        return
    index = shell("cat /sys/class/net/eth0/ifindex").strip()
    print("      " + shell(f"ip address add {SCHOOL}60/24 broadcast + dev eth0; "
                           f"ip route add {SCHOOL}0/24 dev eth0 src {SCHOOL}60 table {1000 + int(index)}; ip route show table all | grep {SCHOOL}"))


def ways_in():
    """Things a restart of the app or a change of the networks takes away."""
    join()
    index = shell("cat /sys/class/net/eth0/ifindex").strip()
    table = 1000 + int(index)
    shell(f"ip route replace {OUTSIDE}/32 via {SCHOOL}1 dev eth0 table {table}; ip -6 address add 2001:db8:77::60/64 dev eth0 nodad; "
          f"ip -6 route replace 2001:db8:77::/64 dev eth0 table {table}; ip -6 route replace {OUTSIDE6}/128 via 2001:db8:77::1 dev eth0 table {table}")
    hook("school_is_mobile")


class Outside(http.server.BaseHTTPRequestHandler):
    """A public website. Writes down who asked."""
    asked = []

    def do_GET(self):
        Outside.asked.append(self.client_address[0])
        self.send_response(200)
        self.end_headers()

    def log_message(self, *_):
        pass


class Website(http.server.ThreadingHTTPServer):
    address_family = socket.AF_INET6  # and IPv4 too


def answer_udp(there):
    while True:
        data, who = there.recvfrom(100)
        Outside.asked.append("udp " + who[0])
        there.sendto(b"H", who)


def around():
    """What an app of a pupil gets that ties itself to each network, in every way Android has for that."""
    text = shell(f"am broadcast -f 32 -n {AROUND}/.Around --es hosts {OUTSIDE},{OUTSIDE6} --ei port {website.server_port}")
    found = re.search(r'result=1, data="(.*)"', text, re.S)
    return dict(part.split("=") for part in found.group(1).split()) if found else {"failed": text}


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

website = Website(("::", 0), Outside)
threading.Thread(target=website.serve_forever, daemon=True).start()
by_udp = socket.socket(socket.AF_INET6, socket.SOCK_DGRAM)
by_udp.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 0)
by_udp.bind(("::", website.server_port))
threading.Thread(target=answer_udp, args=(by_udp,), daemon=True).start()
app = build_app(tempfile.mkdtemp(), AROUND, "".join(f'<uses-permission android:name="android.permission.{name}" />' for name in
                                                    ("INTERNET", "ACCESS_NETWORK_STATE", "CHANGE_NETWORK_STATE"))
                + '<application><receiver android:name=".Around" android:exported="true" /></application>', f"{HERE}/around")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
installed = adb("install", "-r", app)
check("an app that will try to get around the block", "Success" in installed, installed)

say("Setup as a teacher tablet")
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({
    "device.json": {"room": "r900", "number": "99", "role": "teacher"},
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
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
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
    "classroom.json": {"private_key": private},
    "netdrives.json": {"services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://drive.schule.test:8765/", "personal": True}]}]},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180))
ways_in()


def drive():
    """files.py is a server and the checks of a drive in one."""
    run = subprocess.run([sys.executable, f"{HERE}/files.py"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=900,
                         env={**os.environ, "GUPPY_AFTER_START": "school_is_mobile"})
    lines = run.stdout.splitlines()
    good = run.returncode == 0 and sum(line.startswith("ok  ") for line in lines) > 10 and not any(line.startswith("FAIL") for line in lines)
    if not good:  # all of it, but not as results of this test
        print("\n".join("      | " + line for line in [f"files.py ended with {run.returncode}", *lines]), flush=True)
    return good, "see above\n"


def reaches_internet():
    """As an ordinary user: the block does not hold for root. 3003 is the group "inet"."""
    return "HTTP" in shell("(printf 'GET / HTTP/1.0\\r\\n\\r\\n'; sleep 3) | timeout 8 su 2000,2000,3003 toybox nc -w 3 1.1.1.1 80 | head -c 4")


check("the internet is there", until(reaches_internet, 20))
free = around()
ways = [f"{network}.{how}.{protocol}" for network, protocols in (("wifi", ("tcp4", "udp4")), ("mobile", ("tcp4", "udp4", "tcp6", "udp6")))
        for how in ("process", "socket") for protocol in protocols]
check("an app may choose between the networks, with TCP and UDP, IPv4 and IPv6", all(free.get(way) == "THROUGH" for way in ways), free)
print(f"      {free}, asked by {sorted(set(Outside.asked))}")
check("only the school knows the name of the drive", "192.168.77.1" not in shell("ping -c1 -W2 drive.schule.test 2>&1"))
good, said_there = drive()
check("the drive works, also by its name", good, said_there + networks())
# A free port of adb's choice: a fixed one may just be in use by one of the many connections of this computer.
said_there = adb("forward", "tcp:0", "tcp:47100").strip()
if not check("adb leads to the tablet", said_there.isdigit(), said_there):
    end()
teacher = Teacher(key, "r900-08", port=int(said_there))
if not check("a teacher is there", until(lambda: teacher.state, 20)):
    end()
teacher.send(cmd="internet", on=True)
if check("the internet is blocked", teacher.becomes("internet", True, 30), teacher.state):
    check("really", not reaches_internet())

    def nobody_gets_around():
        Outside.asked.clear()
        tried = around()
        print(f"      {tried}")
        return len(tried) > 3 and "THROUGH" not in tried.values() and not Outside.asked, (tried, Outside.asked)
    good, tried = nobody_gets_around()
    check("no app gets around it", good, tried)
    good, said_there = drive()
    check("the drive works all the same", good, said_there + networks())
    # Without the preferred network Android uses the other one. Nothing may slip through on the way.
    hook("admin")  # nobody but the app may switch the Wi-Fi of a pupil tablet from Android 13 on
    shell("svc wifi disable")
    check("still blocked with the other network alone", until(lambda: "wlan0" not in shell("ip -4 -o addr show"), 20)
          and not reaches_internet() and teacher.state.get("internet"), teacher.state)
    ways_in()
    good, tried = nobody_gets_around()
    check("and no app gets around it there", good, tried)
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-800:])
end()
