#!/usr/bin/env python3
"""The teacher tablet: the real page "Classroom" on a fresh emulator, touched as a teacher would, with a pupil device
of Goldfish OS on this computer (android/classroom/src/test/goldfish/device.sh; it runs as root and needs "sudo").

    GUPPY_APK      the test build
    GOLDFISH_OS    a checkout of goldfish-os
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

The tablet and the device share a network (network.sh), and nobody tells the tablet where the device is.
"""
import json
import os
import subprocess
import tempfile
import time

import dav
from tablet import (APP, OUT, Picture, Teacher, adb, boot_count, check, close, end, find, give_up, hook, nodes, on_top, own_address, reconnect, reset_done, said, say, school_key,
                    sees, set_up, shell, shot, state, tap, until)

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
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
    "classroom.json": {"private_key": private},
    "netdrives.json": {"services": [{"name": "E2E", "drives": [{"name": "E2E", "url": "dav://10.0.2.2:8765/", "personal": True}]}]},
}, os.environ["GUPPY_APK"])
until(reset_done, 60)


def skip_sign_in():
    """With a network drive a session begins with the page for the sign-in, on every tablet."""
    if not sees("Continue without signing in", "Username", seconds=60):
        return False
    # After the PIN Android's keyboard is up or still on its way, and the button is below it.
    keyboard = lambda: "mInputShown=true" in shell("dumpsys input_method | grep -o 'mInputShown=[a-z]*'")
    if until(keyboard, 5):
        shell("input keyevent BACK")
        until(lambda: not keyboard(), 10)
    return tap("Continue without signing in")


check("the sign-in can be skipped", skip_sign_in(), said())
if any("isn't responding" in word for word in said()):  # Android's own dialog lies over everything: who hangs, and why?
    print("".join(f"      | {line[:300]}\n" for line in shell("logcat -d -v time | grep -A8 'ANR in'; logcat -b events -d -v time | grep am_anr").splitlines()[:40]), flush=True)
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

say("The whole room")
tap("Screens")
check("the screen is locked", device.becomes("locked", True), device.state)
check("the tile says so", sees("Locked"), said())
tap("Screens")
check("and unlocked", device.becomes("locked", False), device.state)
tap("Network drives")
check("the drives are locked", device.becomes("drives", True), device.state)
tap("Network drives")
check("and free again", device.becomes("drives", False), device.state)

say("View and control")
tap("r900-07")
check("the large view opens", sees("View", "Control"), said())


def view():
    """Where the picture stands: below the bar, as large as fits, in the middle."""
    whole = Picture()
    top = max((node.bottom for node in [find("Control")] if node), default=0) + 24
    room = whole.height - top - 60
    width = min(whole.width, room * SIZE[0] // SIZE[1])
    height = width * SIZE[1] // SIZE[0]
    left, up = (whole.width - width) // 2, top + (room - height) // 2
    return left, up, left + width, up + height


def view_shows(test):
    return test(quarters(*view()))


check("with the picture of the device", until(lambda: view_shows(is_device), 20), (view(), quarters(*view()), said(), log_of_device()))
shot("teacher-3-view")
left, up, right, down = view()
middle = (left + right) // 2, (up + down) // 2
before = len(lines())
shell(f"input tap {middle[0]} {middle[1]}")
time.sleep(2)
check("watching sends nothing", len(lines()) == before, lines()[-5:])
tap("Control")
time.sleep(2)
shell(f"input tap {middle[0]} {middle[1]}")
pressed = until(lambda: any(kind == "pointer" and mask & 1 for kind, mask, *_ in lines()[before:]), 15)
clicks = [event for event in lines()[before:] if event[0] == "pointer" and event[1] & 1]
check("a touch becomes a click at the same place", pressed and abs(clicks[0][2] - SIZE[0] // 2) < 40 and abs(clicks[0][3] - SIZE[1] // 2) < 40, clicks[:3])
check("which is let go", until(lambda: lines()[-1:] and lines()[-1][:2] == ["pointer", 0], 5), lines()[-3:])
check("and what it does comes back", until(lambda: close(Picture().at(*middle), WHITE), 15), Picture().at(*middle))
tap("Keyboard")
time.sleep(2)
before = len(lines())
shell("input text goldfish7")


def typed():
    return "".join(chr(event[2]) for event in lines()[before:] if event[0] == "key" and event[1] and event[2] < 128)


check("typing arrives", until(lambda: typed() == "goldfish7", 15), typed())
shot("teacher-4-control")
shell("input keyevent BACK")  # the keyboard
if find("Lock"):
    tap("Lock")
check("locked from the large view", device.becomes("locked", True), device.state)
check("the view says that nothing can be controlled", sees("The device is locked. Control works again after unlocking."), said())
tap("Unlock")
check("unlocked again", device.becomes("locked", False), device.state)
tap("Close")
check("back in the overview", sees("All devices"), said())

say("Show the own screen")
tap("Show screen")
check("the device shows it in full screen", device.becomes("shown", "fullscreen"), device.state)
if check("the picture arrives", until(lambda: shown().get("pictures", 0) > 0, 30), shown()):
    def same():
        own_screen, there = Picture(), shown()
        return all(close(own_screen.at(own_screen.width * int(x) // 8, own_screen.height * int(y) // 8), there["at"][f"{x},{y}"], 24)
                   for x in (1, 4, 7) for y in (1, 4, 7))
    check("and it is the tablet's screen", until(same, 15), shown())
    check("the page stays in front", on_top("TeacherActivity"), shell("dumpsys activity activities | grep ResumedActivity"))
    pictures = shown()["pictures"]
    shell("am start -a android.settings.SETTINGS")
    check("another app opens", until(lambda: on_top("settings")))
    # "How many" as well: the newest picture must be one from after the change.
    if not check("also outside the app", until(lambda: shown()["pictures"] > pictures and same(), 15), (pictures, shown())):
        now = Picture()
        print("on the screen: " + ", ".join(f"{x},{y}=" + "%02x%02x%02x" % now.at(now.width * x // 8, now.height * y // 8)
                                            for x in (1, 4, 7) for y in (1, 4, 7)))
        print("recorded:      " + hook("last_picture"))
    shot("teacher-5-showing")
    shell("input keyevent HOME")
    tap("Classroom")
shell("settings put system screen_off_timeout 10000; am start -a android.settings.SETTINGS")
time.sleep(25)
check("the screen stays on while it is shown, also in another app", "mWakefulness=Awake" in shell("dumpsys power | grep mWakefulness="))
shell("input keyevent SLEEP")
time.sleep(20)
check("switched off, the showing goes on for a moment", device.state.get("shown") == "fullscreen", device.state)
check("and then ends", device.becomes("shown", "", seconds=60), device.state)
shell("settings put system screen_off_timeout 1800000; input keyevent WAKEUP; wm dismiss-keyguard; sleep 1; input text 2580; input keyevent ENTER; sleep 1; input keyevent HOME")
tap("Classroom")
check("the page says why", sees("The screen was off for a minute, so it is no longer shown."), said())
tap("Show screen")
check("shown again", device.becomes("shown", "fullscreen"), device.state)
tap("Stop showing")
check("the showing ends", device.becomes("shown", ""), device.state)
check("and with it the recording", until(lambda: "CaptureService" not in shell(f"dumpsys activity services {APP}"), 15))

say("Laid aside with an open class")


def connections():
    """Of the tablet, as the device sees them."""
    out = subprocess.run(["sudo", "-n", "ss", "-Htn", "state", "established", "sport", "=", ":47100"], stdout=subprocess.PIPE, text=True, check=False).stdout
    return sum(own_address() in line for line in out.splitlines())


tap("Screens")
check("the screen is locked", device.becomes("locked", True), device.state)
check("the tablet is connected", until(lambda: connections() > 0, 10))
tap("r900-07")
check("a large view is open", sees("View", "Control"), said())
shell("dumpsys battery unplug; input keyevent SLEEP")
time.sleep(5)
check("it still is with its screen off", connections() > 0)
check("an end is planned", "CLASS_RESTS" in shell("dumpsys alarm"))
shell(f"am broadcast -a {APP}.CLASS_RESTS -p {APP}")  # as the alarm does ten minutes later
check("then nobody is connected any more", until(lambda: not connections(), 10), connections())
time.sleep(8)
check("and nobody tries again", not connections())
check("the lock stays on the device", device.state.get("locked") is True, device.state)
begin = time.monotonic()
shell("input keyevent WAKEUP")
back = until(connections, 9) and time.monotonic() - begin
check("connected again as soon as the screen is on", back, networks())
print(f"      after {back:.1f} s, before anybody has unlocked the tablet")
shell("wm dismiss-keyguard; sleep 1; input text 2580; input keyevent ENTER; dumpsys battery reset")
check("the class is still open, without the large view and its old picture", sees("All devices", seconds=30), said())
check("with the device", sees("r900-07", seconds=10), said())
tap("Screens")
check("and unlocks the device", device.becomes("locked", False), device.state)

say("The next teacher finds nothing of this one")
(dav.ROOT / "Notiz.txt").write_text("x")
dav.start()
KEEPER = "com.android.chrome"
PIN = 2580


def unlock():
    """The lock of the school, which only teachers know."""
    for go in range(1, 4):
        shell("input keyevent WAKEUP; wm dismiss-keyguard")
        time.sleep(2)
        shell(f"input text {PIN}; input keyevent ENTER")
        if until(lambda: "isKeyguardShowing=true" not in shell("dumpsys window | grep -o 'isKeyguardShowing=[a-z]*'"), 20):
            return True
        # Right after a start Android's page may not take the keys yet, as for a person who types too early.
        print(f"note  still locked after the PIN ({go})", flush=True)
        shell("input keyevent SLEEP")
        time.sleep(2)
    return False


def use():
    """Something of a person in an app and in the shared folder."""
    shell(f"mkdir -p /data/data/{KEEPER}/files; echo x > /data/data/{KEEPER}/files/of-mia; echo x > /sdcard/Download/of-mia.txt")
    return "yes" in shell(f"test -e /data/data/{KEEPER}/files/of-mia && echo yes")


def is_clean():
    return "yes" not in shell(f"test -e /data/data/{KEEPER}/files/of-mia -o -e /sdcard/Download/of-mia.txt && echo yes")


def works_again(when, since=None):
    """[since]: when somebody could begin, to tell how long a teacher waits."""
    since = since or time.monotonic()
    check(f"{when}: nothing of the person is left", until(reset_done, 180) and is_clean(), state())
    empty = time.monotonic() - since
    check(f"{when}: the lock of the school stays", state().get("screen_lock") is True, state())
    check(f"{when}: the sign-in comes first and can be skipped", skip_sign_in(), said())
    check(f"{when}: the classroom opens and finds the device", tap("Classroom") and sees("r900-07", seconds=60), said())
    print(f"note  {when}: empty after {empty:.0f} s, the classroom with its device after {time.monotonic() - since:.0f} s", flush=True)
    shot("teacher-7-" + when.replace(" ", "-"))
    tap("Close")


tap("Close")
shell("input keyevent HOME")
answer = hook("sign_in", f"--es user {dav.USER} --es password {dav.PASSWORD}")
check("a teacher signs in and leaves something", answer == "ok" and use(), answer)
answer = hook("sign_out")
check("signs out", answer == "ok", answer)
works_again("after signing out")

check("somebody leaves something", use())
hook("day_before")
shell("input keyevent SLEEP")
time.sleep(2)
shell("input keyevent WAKEUP")
until(lambda: state().get("resetting"), 20)
unlock()
works_again("on a new day", time.monotonic())

check("somebody leaves something", use())
boot = boot_count()
adb("reboot")
time.sleep(20)
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1" and boot_count() > boot, 240)
time.sleep(5)
check("the lock of the school opens", unlock())
unlocked = time.monotonic()
reconnect(boot + 1)
shell("svc wifi disable")
until(own_address, 30)
works_again("after a restart", unlocked)

say("The end")
tap("Classroom")
sees("r900-07", seconds=60)
# The connections that stand have processes of their own.
subprocess.run(["sudo", "-n", "pkill", "-f", "sshd.*goldfish-test-sshd_config"], check=False)
subprocess.run(["sudo", "-n", "pkill", "-f", "sshd.*goldfish-classroom"], check=False)
check("a device that is gone is not reachable", sees("Not reachable", "Switched off or not in the network", seconds=40), said())
shot("teacher-6-gone")
tap("Close")
check("start screen in front again", until(lambda: on_top("HomeActivity")))

say("Emptied: also what the keyboard remembers, as on a pupil's tablet")
keyboard = shell("settings get secure default_input_method").split("/")[0].strip()
remembered = f"/data/data/{keyboard}/files/goldfish-test-mark"
shell(f"mkdir -p /data/data/{keyboard}/files; echo x > {remembered}")
check("the keyboard has something to forget", "goldfish-test-mark" in shell(f"ls {remembered}"), keyboard)
last = state().get("reset_time")
hook("reset")
check("the reset ran", until(lambda: state().get("reset_time") != last and reset_done(), 180), state())
check("what the keyboard remembers is gone", "No such file" in shell(f"ls {remembered} 2>&1"))
check("the reset has woken the keyboard", "keyboard has not come up" not in shell("logcat -d -s Guppy:*"))
check("and closed it again", "mInputShown=true" not in shell("dumpsys input_method"))
check("the same keyboard is chosen", shell("settings get secure default_input_method").split("/")[0].strip() == keyboard)
check("the sign-in comes after it too", skip_sign_in(), said())
check("start screen in front after it", until(lambda: on_top("HomeActivity")))
answer = shell("locksettings clear --old 2580").strip()
check("the screen lock cannot be taken away", "verified" in shell("locksettings verify --old 2580").lower(), answer)
print("      " + answer[:200])
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])
end()
