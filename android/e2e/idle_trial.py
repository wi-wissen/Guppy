#!/usr/bin/env python3
# Trial, not for main: a teacher tablet with an open class and its screen off.
"""The teacher tablet: the real page "Classroom" on a fresh emulator, touched as a teacher would, with a pupil device
of Goldfish OS on this computer (android/classroom/src/test/goldfish/device.sh; it runs as root and needs "sudo").

    GUPPY_APK      the test build
    GOLDFISH_OS    a checkout of goldfish-os
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

The tablet and the device share a network (network.sh), and nobody tells the tablet where the device is.
"""
import json
import os
import re
import subprocess
import tempfile
import time

from tablet import (APP, OUT, Picture, Teacher, check, close, end, find, give_up, hook, nodes, on_top, own_address, reset_done, said, say, school_key,
                    sees, set_up, shell, shot, tap, until)

HERE = os.path.dirname(os.path.abspath(__file__))
SCREEN = "/run/goldfish-test"
RED, GREEN, BLUE, YELLOW, WHITE = (200, 40, 40), (40, 160, 60), (40, 60, 200), (220, 180, 40), (255, 255, 255)
SIZE = 1280, 800


def lines():
    """What arrived at the device, newest last."""
    try:
        with open(SCREEN + "/input.jsonl", encoding="utf-8") as f:
            return [json.loads(line) for line in f]
    except FileNotFoundError:
        return []


def shown():
    try:
        with open(SCREEN + "/shown.json", encoding="utf-8") as f:
            return json.load(f)
    except (FileNotFoundError, ValueError):
        return {}


def quarters(left, top, right, bottom):
    """The four colours of the device's screen, within these edges of the tablet's."""
    picture = Picture()
    w, h = right - left, bottom - top
    return [picture.at(left + w * x, top + h * y) for x, y in ((.25, .3), (.75, .3), (.25, .7), (.75, .7))]


def is_device(colours):
    return all(close(a, b) for a, b in zip(colours, (RED, GREEN, BLUE, YELLOW)))


folder = tempfile.mkdtemp()
key = school_key(folder)

say("A pupil device of Goldfish OS")
with open(f"{OUT}/device.log", "w", encoding="utf-8") as log:
    subprocess.Popen(["sudo", "-n", "GUPPY_SCREEN=1", f"GUPPY_PYTHON={os.environ.get('GUPPY_PYTHON', '/usr/bin/python3')}",
                      f"{HERE}/../classroom/src/test/goldfish/device.sh", os.environ["GOLDFISH_OS"], key, OUT],
                     stdin=subprocess.DEVNULL, stdout=log, stderr=log)


def log_of_device():
    try:
        with open(f"{OUT}/goldfish-classroomd.log", encoding="utf-8", errors="replace") as f:
            return f.read()[-1500:]
    except OSError:
        return ""


def announced():
    return "announced as r900-07" in log_of_device()


if not until(announced, 60):
    give_up("the device is there", open(f"{OUT}/device.log", encoding="utf-8").read()[-1500:])
device = Teacher(key, "r900-07")
check("it lets the school key in", until(lambda: device.state, 20))
device.send(cmd="pictures", on=True)
check("and sends pictures", until(lambda: device.pictures, 20), log_of_device())
device.send(cmd="pictures", on=False)
if os.environ.get("GUPPY_DEVICE_ONLY"):  # without an emulator
    end()

say("Setup as a teacher tablet")
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({
    "device.json": {"room": "r900", "number": "99", "role": "teacher"},
    "admin.json": {"password": "e2e-password"},
    "classroom.json": {"private_key": private},
}, os.environ["GUPPY_APK"])
until(reset_done, 60)
shell("input keyevent HOME")
check("start screen in front", until(lambda: on_top("HomeActivity"), 30))
check("without a screen lock there is no classroom", sees("A teacher tablet needs a screen lock.") and not find("Classroom"), said())
shot("teacher-1-no-lock")
# As somebody who sets it up: away from the start screen and back.
shell("am start -a android.settings.SETTINGS")
until(lambda: on_top("settings"))
print("      " + shell("locksettings set-pin 2580").strip())
time.sleep(3)
shell("input keyevent HOME")


def networks():
    return shell("ip -4 -o addr show; dumpsys connectivity | grep -m1 'Active default network'; dumpsys connectivity | grep -o 'NetworkAgentInfo.*state: [^ ]*' | cut -c1-200; "
                 f"logcat -d -v time --pid=$(pidof {APP}) | grep -iE 'mdns|classroom|r900' | tail -30")


say("Find the device")
# The emulator's own Wi-Fi uses the same addresses, and nobody is there: which one Android takes would be chance.
shell("svc wifi disable")
check("only one network has these addresses", until(lambda: "wlan0" not in shell("ip -4 -o addr show"), 20), networks())
check("the tablet is in the network of the device", until(own_address, 30), shell("ip -4 -o addr show"))
if not tap("Classroom"):
    shot("teacher-no-classroom")
    end()


if not check("the device has a tile", sees("r900-07", seconds=40), said()):
    shot("teacher-no-tile")
    print(networks())
    end()


def tile():
    """The picture on the tile: 16:10, as wide as the tile, which is the smallest thing to touch around the name."""
    page = nodes()
    name = next((node for node in page if "r900-07" in node.words), None)
    around = [node for node in page if name and node.clickable and node.left <= name.left and node.right >= name.right
              and node.top <= name.top and node.bottom >= name.bottom]
    found = min(around, key=lambda node: node.right - node.left, default=None)
    return found and (found.left, found.top, found.right, found.top + (found.right - found.left) * 10 // 16)


def tile_shows(test):
    edges = tile()
    return bool(edges) and test(quarters(*edges))


if not check("with the picture of its screen", until(lambda: tile_shows(is_device), 30), (tile(), said(), log_of_device())):
    print(networks())
    if find("Not reachable"):  # nothing below can work
        shot("teacher-not-reachable")
        end()
shot("teacher-2-overview")


START = time.monotonic()
APP_LOG = "logcat -d -v time -s Guppy:* | tail -15"
OFF, ON = "input keyevent SLEEP", "input keyevent WAKEUP"


def note(text):
    print(f"      [{time.monotonic() - START:6.1f}] {text}", flush=True)


def connected():
    """Connections of the tablet, as the device sees them."""
    out = subprocess.run(["sudo", "-n", "ss", "-Htn", "state", "established", "sport", "=", ":47100"], stdout=subprocess.PIPE, text=True, check=False).stdout
    return sum(ADDRESS in line for line in out.splitlines())


def idle():
    return shell("dumpsys deviceidle get light").strip() + "/" + shell("dumpsys deviceidle get deep").strip()


def step(kind):
    until(lambda: shell(f"dumpsys deviceidle step {kind}; dumpsys deviceidle get {kind}").strip().endswith("IDLE"), 20)


def locks():
    return " | ".join(shell("dumpsys power | grep _WAKE_LOCK | grep guppy; dumpsys wifi | grep 'Multicaster{'; dumpsys activity services " + APP + " | grep -c isForeground=true").split("\n"))


def standing():
    policy = [line.strip()[:230] for line in shell("dumpsys netpolicy").splitlines() if f"UID={UID} " in line]
    note(f"idle {idle()}, connections {connected()}, {policy[:1]}, locks {locks()}")


def switches():
    """How often the threads of the app went to sleep by themselves."""
    pid = shell(f"pidof {APP}").split()[0]
    return sum(int(it) for it in shell(f"cat /proc/{pid}/task/*/status | grep ^voluntary | cut -f2").split())


def burden(name):
    begin, at = switches(), time.monotonic()
    time.sleep(40)
    print(f"LOAD  {name}: {(switches() - begin) * 60 / (time.monotonic() - at):.0f} wakeups/min, connections {connected()}", flush=True)


def wake(name):
    begin = time.monotonic()
    shell(ON)
    at_lock = until(lambda: connected() > 0, 15)
    print(f"RESULT {name}: behind the screen lock connected: {at_lock} after {time.monotonic() - begin:.1f} s, idle {idle()}")
    shell("wm dismiss-keyguard; sleep 1; input text 2580; input keyevent ENTER")
    begin = time.monotonic()
    back = until(lambda: connected() > 0, 60)
    print(f"RESULT {name}: after the unlock connected: {back} after {time.monotonic() - begin:.1f} s, idle {idle()}, in front {on_top('TeacherActivity')}, tile {sees('r900-07', seconds=10)}, "
          f"not reachable: {bool(find('Not reachable'))}")
    time.sleep(3)


ADDRESS = own_address()
UID = re.search(r"(?:userId|appId)=(\d+)", shell(f"dumpsys package {APP}")).group(1)
shell("settings put system screen_off_timeout 1800000; dumpsys battery unplug; dumpsys deviceidle disable all")
print("accessibility:", shell("settings get secure enabled_accessibility_services").strip()[:120])
standing()

say("Screen off, without idle")
burden("screen on, overview")
shell(OFF)
time.sleep(5)
standing()
burden("screen off, class open")
wake("without idle")

shell("dumpsys deviceidle enable all")
for kind in ("light", "deep"):
    say(f"{kind} idle")
    shell(OFF)
    time.sleep(5)
    before = connected()
    step(kind)
    begin = time.monotonic()
    lost = until(lambda: connected() == 0, 45)
    print(f"RESULT {kind}: {before} connection(s) before, lost {lost} after {time.monotonic() - begin:.1f} s")
    standing()
    burden(f"{kind} idle, class open")
    wake(f"{kind} idle")

say("While the own screen is shown")
tap("Show screen")
check("shown", device.becomes("shown", "fullscreen"), device.state)
time.sleep(4)
pictures = shown().get("pictures")
shell(OFF)
time.sleep(8)
note(f"after 8 s: shown {device.state.get('shown')!r}, pictures {pictures} -> {shown().get('pictures')}")
standing()
step("deep")
time.sleep(30)
note(f"deep idle: shown {device.state.get('shown')!r}")
standing()
wake("showing")
note(f"shown {device.state.get('shown')!r}, page says {[it for it in ('Show screen', 'Stop showing') if find(it)]}")
if find("Stop showing"):
    tap("Stop showing")

say("Nothing forced")
begin = time.monotonic()
shell(OFF)
last = None
while time.monotonic() - begin < (400 if os.environ["GUPPY_API"] == "36" else 300):
    now = idle(), connected()
    if now != last:
        note(f"{time.monotonic() - begin:4.0f} s after the screen went off: idle {now[0]}, connections {now[1]}")
        last = now
    time.sleep(3)
wake("nothing forced")
print(shell(APP_LOG))
end()
