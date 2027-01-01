#!/usr/bin/env python3
"""A teacher for the emulator test: signs in with OpenSSH as Goldfish OS does and tries every command.

    classroom.py KEY DEVICE TEST-APP [crash|monitor|help]     (called by run.sh; "adb forward tcp:47100 tcp:47100" must be set)

"crash": only what happens to the internet block when the app dies.
"help": only that somebody can watch and control, and what the teacher sees without the accessibility service.
"monitor": only a second screen with a picture of its own, made by Android's developer options.
Prints "ok" and "FAIL" lines as run.sh does. Only the standard library is needed.
"""
import http.server
import json
import os
import re
import struct
import subprocess
import sys
import tempfile
import threading
import time

from tablet import windows

KEY, DEVICE, TEST_APP = sys.argv[1:4]
CRASH = sys.argv[4:] == ["crash"]
MONITOR = sys.argv[4:] == ["monitor"]
HELP = sys.argv[4:] == ["help"]
APP = "io.github.wi_wissen.goldfish"
NOWHERE = "10.0.2.2:9"  # a light page that says that nobody answers


def check(name, good, detail=""):
    print(f"ok    {name}" if good else f"FAIL  {name}" + (f"\n      {str(detail)[:600]}" if detail else ""), flush=True)
    return good


def adb(*args, raw=False):
    done = subprocess.run(["adb", *args], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
    return done.stdout if raw else done.stdout.decode(errors="replace").replace("\r", "")


def shell(command):
    return adb("shell", command)


def inside(key=None):
    text = shell(f"am broadcast -n {APP}/.E2eReceiver --es do state")
    data = json.loads(text[text.index('data="') + 6:text.rindex('"')])
    return data[key] if key else data


def on_top(name):
    lines = [line for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line]
    return any(name in line for line in lines[:1])


def held():
    return inside("locked_page") and on_top("HomeActivity")


def until(condition, seconds=20):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        try:
            if condition():
                return True
        except (ValueError, KeyError, struct.error, subprocess.TimeoutExpired):
            pass
        time.sleep(0.5)
    return False


# The tablet must prove with a certificate of the school key that it is DEVICE.
known = tempfile.NamedTemporaryFile("w", suffix=".known_hosts", delete=False)
known.write("@cert-authority * " + open(KEY + ".pub").read())
known.close()


def ssh(*command):
    return subprocess.Popen(
        ["ssh", "-T", "-p", "47100", "-i", KEY, "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes",
         "-o", f"HostKeyAlias={DEVICE}", "-o", f"UserKnownHostsFile={known.name}", "-o", "GlobalKnownHostsFile=/dev/null",
         "-o", "StrictHostKeyChecking=yes", "-o", "HostKeyAlgorithms=ssh-ed25519-cert-v01@openssh.com",
         "goldfish-classroom@127.0.0.1", *command],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)


class Control:
    """The connection for commands: the newest state and the newest picture."""

    def __init__(self):
        self.process = ssh()
        self.state, self.picture, self.pictures, self.ended = {}, b"", 0, False
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        while line := self.process.stdout.readline():
            header = json.loads(line)
            payload = self.process.stdout.read(header["size"]) if "size" in header else b""
            if header.get("type") == "state":
                self.state = header
            elif payload:
                self.picture, self.pictures = payload, self.pictures + 1
        self.ended = True

    def send(self, **message):
        self.process.stdin.write(json.dumps(message).encode() + b"\n")
        self.process.stdin.flush()

    def becomes(self, key, value, seconds=20):
        return until(lambda: self.state.get(key) == value, seconds)


class View:
    """"view control": RFB 3.8 with raw pictures."""

    def __init__(self):
        self.process = ssh("view control")
        self.exact(12)
        self.write(b"RFB 003.008\n")
        self.exact(self.exact(1)[0])
        self.write(b"\x01")
        self.exact(4)
        self.write(b"\x01")
        self.width, self.height = struct.unpack(">HH", self.exact(4))
        self.exact(16)
        self.exact(struct.unpack(">I", self.exact(4))[0])
        self.write(struct.pack(">BBHi", 2, 0, 1, 0))

    def exact(self, count):
        data = self.process.stdout.read(count)
        if len(data) != count:
            raise ValueError("the view ended: " + self.process.stderr.read(400).decode(errors="replace"))
        return data

    def write(self, data):
        self.process.stdin.write(data)
        self.process.stdin.flush()

    def frame(self):
        """Asks for everything and returns the number of colours in it."""
        self.write(struct.pack(">BBHHHH", 3, 0, 0, 0, self.width, self.height))
        colours = set()
        assert self.exact(1) == b"\x00"
        _, count = struct.unpack(">BH", self.exact(3))
        for _ in range(count):
            _, _, w, h, encoding = struct.unpack(">HHHHi", self.exact(12))
            assert encoding == 0, encoding
            data = self.exact(w * h * 4)
            colours.update(data[i:i + 3] for i in range(0, len(data), 4 * 97))
        return len(colours)

    def pointer(self, mask, x, y):
        self.write(struct.pack(">BBHH", 5, mask, x, y))

    def tap(self, x, y):
        self.pointer(1, x, y)
        time.sleep(0.05)
        self.pointer(0, x, y)

    def key(self, keysym):
        for down in (1, 0):
            self.write(struct.pack(">BBHI", 4, down, 0, keysym))


class Follower(View):
    """A view that is told when the picture gets another size, as the pages of the teachers are."""

    def __init__(self):
        super().__init__()
        self.sizes = [(self.width, self.height)]
        self.write(struct.pack(">BBHii", 2, 0, 2, 0, -223))
        self.ended = ""
        threading.Thread(target=self.follow, daemon=True).start()

    def shows(self, size):
        """In full or in half: over a slow connection the tablet halves the picture."""
        return self.sizes[-1] in (size, (size[0] // 2, size[1] // 2))

    def follow(self):
        try:
            while True:
                self.write(struct.pack(">BBHHHH", 3, 0, 0, 0, self.width, self.height))
                _, count = struct.unpack(">xBH", self.exact(4))
                for _ in range(count):
                    _, _, w, h, encoding = struct.unpack(">HHHHi", self.exact(12))
                    if encoding == -223:
                        self.width, self.height = w, h
                    else:
                        self.exact(w * h * 4)
                        if self.sizes[-1] != (self.width, self.height):
                            self.sizes.append((self.width, self.height))  # with a picture in it
        except (ValueError, OSError) as e:
            self.ended = str(e)


def show(seconds):
    """The teacher's screen, all orange, as an RFB server over the SSH connection."""
    process = ssh("view show")
    process.stdin.write(b"RFB 003.008\n")
    process.stdin.flush()
    process.stdout.read(12)
    process.stdin.write(b"\x01\x01")
    process.stdin.flush()
    process.stdout.read(1)
    process.stdin.write(b"\0\0\0\0")
    process.stdin.flush()
    process.stdout.read(1)
    width, height = 320, 200
    pixel_format = bytes([32, 24, 0, 1, 0, 255, 0, 255, 0, 255, 16, 8, 0, 0, 0, 0])
    process.stdin.write(struct.pack(">HH", width, height) + pixel_format + struct.pack(">I", 3) + b"e2e")
    process.stdin.flush()
    frame = struct.pack(">BBHHHHHi", 0, 0, 1, 0, 0, width, height, 0) + bytes([0x1F, 0x82, 0xF5, 0]) * (width * height)

    def send():
        try:
            for _ in range(int(seconds * 2)):
                process.stdin.write(frame)
                process.stdin.flush()
                time.sleep(0.5)
        except (BrokenPipeError, ValueError):
            pass

    threading.Thread(target=send, daemon=True).start()
    return process


def why_no_recording():
    for line in shell("logcat -d -v time | grep -E 'START u0|MediaProjection|ANR in|W/Guppy|Displayed|ActivityTaskManager.*(timeout|Timeout)|systemui.*(FATAL|died)' | tail -40;"
                      "dumpsys activity activities | grep -E 'ResumedActivity|Hist  #' | head -12; cmd appops get " + APP + " PROJECT_MEDIA").splitlines():
        print("      | " + line.strip()[:230])


def pixel(x, y):
    """x and y in sixths of the screen."""
    data = adb("exec-out", "screencap", raw=True)
    width, height, _, _ = struct.unpack("<IIII", data[:16])
    at = 16 + (height * y // 6 * width + width * x // 6) * 4
    return tuple(data[at:at + 3])


def middle_pixel():
    return pixel(3, 3)


last_answer = ""


def reaches(address, port, patience=4):
    # As an ordinary user: the VPN of Android does not apply to root. Any answer of a web server counts.
    # 3003 is the group "inet", which the change of the user would drop. The emulator has nc, but no curl.
    global last_answer
    request = 'printf "GET / HTTP/1.0\\r\\n\\r\\n"'
    last_answer = shell(f"su 2000,2000,3003 sh -c '{request} | timeout {2 * patience} nc -w {patience} {address} {port}' 2>&1 | head -c 300")
    return "HTTP/1" in last_answer


control = Control()
if not check("the tablet lets the school key in and proves its name", until(lambda: control.state, 30)):
    control.process.kill()
    print("      " + control.process.stderr.read(2000).decode(errors="replace"))
    sys.exit(1)


def monitor():
    """The note, the lock page and the cover belong on every screen."""
    def displays():
        # The recording of the screen is a display too, but no monitor.
        return set(re.findall(r'DisplayInfo\{"Overlay[^\n]*?displayId (\d+)', shell("dumpsys display")))

    def apps():
        """The pages of apps on the monitor. Without one it repeats the tablet, and what covers that."""
        return [name[1] for window in re.split(r"(?m)^  Window #", shell("dumpsys window windows"))[1:]
                if (name := re.search(r"Window\{\w+ u\d+ ([\w.]+/[\w.$]+)", window.splitlines()[0]))
                and re.search(rf"mDisplayId={number}\b", window) and "mHasSurface=true" in window and not name[1].startswith(APP)]

    def overlays():
        """(display, width, height) of every window that this app has put above the others."""
        return [(display, right - left, bottom - top) for name, display, (left, top, right, bottom) in windows() if name.split()[0] in ("note", "picture", "cover", "card")]

    def there(width, height):
        return [size for display, *size in overlays() if display == number and size[0] >= width and size[1] >= height]

    def pixel():
        """A point on the left of the monitor, as the accessibility service sees it; one picture a second."""
        time.sleep(1.2)
        text = shell(f"am broadcast -n {APP}/.E2eReceiver --es do display_pixel --ei display {number}")
        found = re.search(r'data="([0-9a-f]{8})"', text)
        seen[:] = bytes.fromhex(found[1])[1:4] if found else [text.strip()[-120:]]
        if not found:
            raise ValueError("no picture")  # until() asks again
        return seen

    seen = []

    def what_is_there():
        for line in shell("dumpsys activity activities | grep -E 'Display #|ResumedActivity|mFocusedApp|Hist  #'; dumpsys window windows | grep -E 'Window #|mDisplayId';"
                          "logcat -d -v time | grep -E 'START u0|led away|LockTask|moveTask|W/Guppy' | tail -25; cmd uimode night; settings get system font_scale").splitlines()[:140]:
            print("      | " + line.strip()[:220])

    def light():
        return min(pixel()) > 150

    def covered():
        return bool(there(1280, 600)) and max(pixel()) < 110

    def unplug():
        shell("settings delete global overlay_display_devices")
        check("the monitor is unplugged", until(lambda: not displays()) and until(lambda: {o[0] for o in overlays()} <= {"0"}), overlays())
        check("the tablet is still locked", until(held))
        check("an open view is back on the tablet", until(lambda: follower.shows(tablet), 15) and not follower.ended, (follower.sizes, follower.ended))
        follower.process.kill()
        control.send(cmd="unlock")
        check("and opens", until(lambda: not inside("locked_page")))

    control.send(cmd="pictures", on=True)
    check("without a monitor the note is on the tablet", until(lambda: [o for o in overlays() if o[0] == "0"]), overlays())
    follower = Follower()
    tablet = follower.sizes[0]
    shell("cmd uimode night no; settings put global overlay_display_devices 1280x720/160")
    if not check("a monitor is there", until(displays), shell("dumpsys display | grep DisplayInfo")):
        return
    number = max(displays(), key=int)
    time.sleep(3)
    # Chrome's welcome and its questions lie over a darkened screen. The emulator lets a file switch them off.
    shell("echo '_ --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line;"
          f"pm grant {TEST_APP} android.permission.POST_NOTIFICATIONS; am force-stop {TEST_APP}")
    shell(f"am start --display {number} -a android.intent.action.VIEW -d http://{NOWHERE}/ -p {TEST_APP}")
    if not check("an app is open on it", until(light, 30), seen):
        what_is_there()
    if not until(lambda: re.search(rf"\b{number}: ", shell(f"am broadcast -n {APP}/.E2eReceiver --es do windows"))):
        # Seen on Android 11 with the simulated monitor.
        print("note  Android hides this monitor from accessibility services: no note, cover or picture of it tested")
        control.send(cmd="lock")
        check("the tablet is locked while the focus is on the monitor", until(held) and until(lambda: inside("lock_task") == 1))
        return unplug()
    check("\"Fernansicht aktiv\" is on the monitor too", until(lambda: there(50, 20)), overlays())
    check("and covers nothing else", not there(1280, 600), overlays())
    sizes = []

    def sees_monitor():
        """A new view each time: it keeps its size, and the app needs up to three seconds to change to the monitor."""
        view = View()
        view.process.kill()
        sizes.append((view.width, view.height))
        return sizes[-1] == (1280, 720)

    check("an open view changes to the monitor by itself", until(lambda: follower.shows((1280, 720)), 15), (follower.sizes, follower.ended))
    check("the teacher sees the monitor", until(sees_monitor, 10), (sizes, shell(f"am broadcast -n {APP}/.E2eReceiver --es do windows")))

    control.send(cmd="lock")
    check("the lock covers the monitor", until(covered) and until(held) and until(lambda: inside("lock_task") == 1), overlays())
    looks = []
    for _ in range(6):
        looks.append([size for display, *size in overlays() if display == number])
        time.sleep(1)
    # Android lists the windows from the top down.
    check("the note stays above the cover, and both stay", all(len(s) == 2 and s[0][1] < 600 <= s[1][1] for s in looks), looks)
    control.send(cmd="unlock")
    if not check("the app on it is back", until(lambda: not there(1280, 600)) and until(light), (overlays(), seen)):
        what_is_there()

    control.send(cmd="show", mode="fullscreen")
    control.becomes("shown", "fullscreen")
    process = show(45)

    def orange():
        red, _, blue = pixel()
        return red > 200 and blue < 90

    check("the teacher's screen is on the monitor too", until(lambda: there(1280, 600), 15) and until(orange, 15), (overlays(), seen))
    process.kill()
    control.send(cmd="show", mode="")
    check("and goes away", until(lambda: not there(1280, 600), 30), overlays())

    # The reset ends the app on the monitor, often within a second. From then on there is nothing to cover.
    check("an app is on the monitor before a reset", until(apps), overlays())
    control.send(cmd="reset")
    # The order needs a moment to arrive, and before that the app is there for good reason.
    check("the reset with a monitor begins", until(lambda: inside("resetting"), 15), inside())
    check("during a reset no app is uncovered on the monitor", until(lambda: not apps() or there(1280, 600), 15), (apps(), overlays()))
    uncovered = []

    def ended():
        if (found := apps()) and not there(1280, 600) and apps():
            uncovered.append(found)
        return not inside("resetting") and not there(1280, 600)

    check("until the reset has ended", until(ended, 120) and not uncovered, (uncovered, overlays()))

    shell(f"am start --display {number} -a android.intent.action.VIEW -d http://{NOWHERE}/ -p {TEST_APP}")
    # The lock stops an app that is just opening. This one has to be there, for the moment when the monitor is unplugged.
    check("an app is open on it again", until(lambda: apps() and not time.sleep(2) and apps(), 30), overlays())
    control.send(cmd="lock")
    check("locked once more", until(lambda: there(1280, 600)) and until(lambda: inside("lock_task") == 1), overlays())
    unplug()


if MONITOR:
    try:
        monitor()
    finally:
        shell("settings delete global overlay_display_devices")  # not for the tests that follow
    sys.exit(0)


class Neighbour(http.server.BaseHTTPRequestHandler):
    """Refuses every request, which is an answer too, and remembers when one came from the "internet"."""
    arrived = []

    def handle_one_request(self):
        if self.client_address[0] == OUTSIDE_ADDRESS:
            Neighbour.arrived.append(time.monotonic())
        super().handle_one_request()

    def log_message(self, *_):
        pass


OUTSIDE_ADDRESS = "198.51.100.7"


class NeighbourServer(http.server.ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        # As a web proxy it is asked by every app of the tablet, and some hang up before the answer.
        if not isinstance(sys.exc_info()[1], ConnectionError):
            super().handle_error(request, client_address)


neighbour = NeighbourServer(("0.0.0.0", 0), Neighbour)
threading.Thread(target=neighbour.serve_forever, daemon=True).start()
NEIGHBOUR = ("10.0.2.2", neighbour.server_port)  # this computer, as the emulator sees it
check("the school network answers", until(lambda: reaches(*NEIGHBOUR), 20), last_answer + shell("ip route"))
# An address outside every private network that leads to this computer as well, so the test needs no internet.
# 198.51.100.0/24 is reserved for documentation.
OUTSIDE = (OUTSIDE_ADDRESS, neighbour.server_port)
subprocess.run(["sudo", "-n", "ip", "address", "replace", OUTSIDE[0] + "/32", "dev", "lo"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
outside = check("a public address answers", until(lambda: reaches(*OUTSIDE), 20), last_answer)


def crash_while_blocked():
    if not check("internet blocked", control.becomes("internet", True), control.state):
        return
    # On the tablet itself, because adb goes away for a moment when the app starts again.
    loop = f'end=$(($(date +%s) + 40)); while [ $(date +%s) -lt $end ]; do printf "GET / HTTP/1.0\\r\\n\\r\\n" | timeout 1 nc -w 1 {OUTSIDE[0]} {OUTSIDE[1]}; done'
    for _ in range(4):
        subprocess.Popen(["adb", "shell", f"setsid su 2000,2000,3003 sh -c '{loop}' >/dev/null 2>&1 &"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(4)
    before = [at for at in Neighbour.arrived if at > started]
    check("nothing gets out before", not before, before)
    old, killed = shell(f"pidof {APP}").strip(), time.monotonic()
    shell(f"kill -9 {old}")
    time.sleep(30)
    came = [round(at - killed, 2) for at in Neighbour.arrived if at > killed]
    print(f"note  {len(came)} requests got out after the app had died{f', the last one after {came[-1]} s' if came else ''}")
    check("the block outlives the app", not came, came[:20])

    def again():
        now = shell(f"pidof {APP}").strip()
        return now.isdigit() and now != old

    if not until(again, 60):
        adb("kill-server")
        until(again, 60)
    adb("forward", "tcp:47100", "tcp:47100")

    def opened():
        """It closes USB debugging when it starts, and the test build opens it again."""
        return again() and bool(re.search(r'"usb_opened":[1-9]', shell(f"am broadcast -n {APP}/.E2eReceiver --es do state")))

    until(opened, 60)
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(6):
        second = Control()
        if second.becomes("internet", True, 10):
            break
        second.process.kill()
    check("the teacher sees the block again", second.state.get("internet") is True, second.state)
    second.send(cmd="internet", on=False)
    check("and can lift it", second.becomes("internet", False) and until(lambda: reaches(*OUTSIDE), 20), second.state)


if CRASH:
    if outside:
        started = time.monotonic() + 1
        control.send(cmd="internet", on=True)
        crash_while_blocked()
    sys.exit(0)


def help_works():
    check("the teacher is offered remote control", until(lambda: "control" in control.state.get("features", [])), control.state)
    control.send(cmd="pictures", on=True)
    check("an overview picture arrives", until(lambda: control.picture[:4] == b"RIFF", 30), control.state)
    check("as a recording, not as single pictures", until(lambda: inside("recording"), 25))
    view = View()
    check("a large view with a picture", until(lambda: view.frame() > 5, 15))
    check("\"Fernansicht aktiv\" stands above everything", windows("note"), windows())
    shell(f"am start -n {APP}/.E2eFieldActivity")
    if check("the test page is open", until(lambda: on_top("E2eFieldActivity"))):
        time.sleep(2)
        view.tap(view.width // 2, int(view.height * 0.66))
        check("a click arrives", until(lambda: inside("clicks") == 1), inside("clicks"))
    view.process.kill()
    shell("input keyevent HOME")


if HELP:
    help_works()
    services = shell("settings get secure enabled_accessibility_services").strip()
    shell("settings delete secure enabled_accessibility_services")
    check("switched off, the teacher is no longer offered remote control", until(lambda: "control" not in control.state.get("features", ["control"])), control.state)
    # Watching goes on, and Guppy itself shows the note then.
    check("and nobody can watch unnoticed", until(lambda: windows("note"), 15), control.state)
    before = control.pictures
    shell("input keyevent HOME; am start -n " + APP + "/.E2eFieldActivity")
    check("the overview goes on without the service", until(lambda: control.pictures > before, 30) and control.state.get("picture") == "ok", control.state)
    shell("input keyevent HOME")
    shell(f"settings put secure enabled_accessibility_services {services}; settings put secure accessibility_enabled 1")
    check("switched on again, it is back", until(lambda: "control" in control.state.get("features", [])), control.state)
    sys.exit(0)

state = control.state
check("it says that it is Android", state.get("platform") == "android", state)
check("room and seat", (state.get("room"), state.get("seat")) == ("e2e", "01"), state)
# The recording begins with the connection. An app that opens in the same moment must not keep it from starting.
control.send(cmd="pictures", on=True)
shell(f"monkey -p {TEST_APP} -c android.intent.category.LAUNCHER 1")
check("an overview picture arrives", until(lambda: control.picture[:4] == b"RIFF" and control.picture[8:12] == b"WEBP", 30), control.state)
check("and the state says so", control.becomes("picture", "ok"), control.state)
if not check("as a recording, not as single pictures", until(lambda: inside("recording"), 25)):
    why_no_recording()
# Somebody works in an app when the teacher stops and starts to watch.
control.send(cmd="pictures", on=False)
quiet = until(lambda: not inside("recording"))
shell(f"monkey -p {TEST_APP} -c android.intent.category.LAUNCHER 1")
check("an app is open and nobody records", quiet and until(lambda: on_top(TEST_APP)), control.state)
time.sleep(3)
control.send(cmd="pictures", on=True)
again = until(lambda: inside("recording"), 25)
time.sleep(2)
if not check("the app stays in front when the teacher starts to watch", again and on_top(TEST_APP), (again, shell("dumpsys activity activities | grep ResumedActivity"))):
    why_no_recording()
shell("input keyevent HOME")
until(lambda: on_top("HomeActivity"))
check("\"Fernansicht aktiv\" stands above everything", windows("note"), windows())

control.send(cmd="lock")
check("lock", until(held) and control.becomes("locked", True), control.state)
control.send(cmd="unlock")
check("unlock", until(lambda: not inside("locked_page")) and control.becomes("locked", False), control.state)

control.send(cmd="internet", on=True)
if check("internet blocked", control.becomes("internet", True), control.state):
    if outside:
        # The rules of the VPN reach every app a moment after it is up.
        check("no way out", until(lambda: not reaches(*OUTSIDE), 10) and not any(reaches(*OUTSIDE) for _ in range(3)), last_answer)
    check("the school network stays", reaches(*NEIGHBOUR))
control.send(cmd="internet", on=False)
check("internet back", control.becomes("internet", False), control.state)


def lift():
    """Seconds from the teacher's click until an app gets out again; None if the block did not come or stays."""
    control.send(cmd="internet", on=True)
    if not control.becomes("internet", True) or not until(lambda: not reaches(*OUTSIDE, 1), 10):
        return None
    begin = time.monotonic()
    control.send(cmd="internet", on=False)
    return time.monotonic() - begin if until(lambda: reaches(*OUTSIDE, 1), 60) else None


if outside:
    # What a teacher sees. Before the web proxy below, which spoils Android's opinion of its networks.
    lifts = [lift() for _ in range(20)]
    print("      lifting the internet block took " + ", ".join("-" if took is None else f"{took:.1f}" for took in lifts) + " s")
    check("20 times the way out is there within 5 s", all(took is not None and took <= 5 for took in lifts), lifts)
# The school network stays open, so a web proxy in it would lead around the block.
shell(f"settings put global http_proxy {NEIGHBOUR[0]}:{NEIGHBOUR[1]}")
time.sleep(2)
control.send(cmd="internet", on=True)
check("with a web proxy nobody claims that it is blocked", not control.becomes("internet", True, 25), control.state)
shell("settings put global http_proxy :0")
time.sleep(2)
control.send(cmd="internet", on=True)
if check("without it the block works", control.becomes("internet", True, 25), control.state):
    shell(f"settings put global http_proxy {NEIGHBOUR[0]}:{NEIGHBOUR[1]}")
    check("a proxy that comes later is noticed", control.becomes("internet", False, 30), control.state)
    shell("settings put global http_proxy :0")
    check("and the block comes back without it", control.becomes("internet", True, 30), control.state)
    check("as a VPN", until(lambda: "tun0" in shell("ip -o link show")), shell("ip -o link show"))
control.send(cmd="internet", on=False)
check("internet back again", control.becomes("internet", False), control.state)
check("without a VPN", until(lambda: "tun0" not in shell("ip -o link show")), shell("ip -o link show"))
if outside:
    # Because of the wrong proxy Android has judged mobile data to be without internet. Now and then the Wi-Fi of
    # the emulator has no way out from the start; Android then stays in it until it looks at mobile data again, which
    # it does after 1, 2, 4 … 64 seconds.
    check("reaches the internet again", until(lambda: reaches(*OUTSIDE), 90), last_answer + shell("ip route"))
for block in ("webfilter", "localsend", "storage", "media"):
    control.send(cmd=block, on=True)
    good = control.becomes(block, True)
    control.send(cmd=block, on=False)
    check(f"{block} on and off", good and control.becomes(block, False), control.state)

view = View()
size = shell("wm size").split()[-1]
check(f"large view in full size ({view.width}x{view.height}, screen {size})",
      sorted((view.width, view.height)) == sorted(int(part) for part in size.split("x")))
check("with a picture", until(lambda: view.frame() > 5, 15))
shell(f"monkey -p {TEST_APP} -c android.intent.category.LAUNCHER 1")
check("an app is open", until(lambda: not on_top(APP)))
view.key(0xFFEB)
check("the Windows key leads home", until(lambda: on_top("HomeActivity")))
time.sleep(1)


shell(f"am start -n {APP}/.E2eFieldActivity")
if check("the test page is open", until(lambda: on_top("E2eFieldActivity"))):
    time.sleep(2)
    view.tap(view.width // 2, int(view.height * 0.66))
    check("a click arrives", until(lambda: inside("clicks") == 1), inside("clicks"))
    view.tap(view.width // 2, int(view.height * 0.18))
    time.sleep(1.5)
    # At once, faster than any app draws: every letter must arrive, in order, also in a password field.
    for letter in "Fast-typed 42":
        view.key(ord(letter))
    view.key(0xFF0D)
    check("fast typing arrives in a password field", until(lambda: inside("sent") == "Fast-typed 42"), inside("sent"))
    if inside("sent") != "Fast-typed 42":
        print(shell("uiautomator dump /sdcard/ui.xml >/dev/null; grep -o 'class=[^>]*EditText[^>]*' /sdcard/ui.xml; rm /sdcard/ui.xml")[:600])
    # The first one closes the keyboard, and Android ignores one that comes while it is closing.
    for _ in range(5):
        view.key(0xFF1B)
        time.sleep(2)
        if not on_top("E2eFieldActivity"):
            break
    check("Esc is back", not on_top("E2eFieldActivity"))
shell("input keyevent HOME")
answer = shell(f"am start -n {APP}/.AdminActivity")
if check("the device setup is open", until(lambda: on_top("AdminActivity")), answer + shell("logcat -d -v time -s ActivityTaskManager:I | tail -12")):
    check("the teacher sees why there is no picture", control.becomes("picture", "private"), control.state)
    before = inside("failed_logins")
    for letter in "wrong":
        view.key(ord(letter))
    view.key(0xFF0D)
    time.sleep(3)
    check("and cannot type there", inside("failed_logins") == before, inside("failed_logins"))
    shell("input keyevent HOME")
    check("the picture is back afterwards", control.becomes("picture", "ok"), control.state)
    if not check("and the start screen is really on the screen", until(lambda: max(max(pixel(x, y)) for x, y in ((2, 2), (4, 2), (2, 4), (5, 5))) > 40, 10)):
        for line in shell("dumpsys SurfaceFlinger | grep -iE 'snapshot|transition|leash|black|dim' | head -30").splitlines():
            print("      + " + line.strip()[:200])
view.process.kill()


def recording(on):
    control.send(cmd="pictures", on=on)
    return until(lambda: inside("recording") == on, 30)


def typed(text):
    """One letter after the other, as a person does. Android's keyboard sleeps after the recording was asked for, wakes up
    with the next letter, and letters within the same few milliseconds can overtake each other there."""
    for letter in text:
        shell(f"input text {letter}")


# Somebody is typing when the teacher starts and stops to watch.
check("nobody records any more", recording(False), control.state)
shell(f"am start -n {APP}/.E2eFieldActivity")
if check("the test page is open again", until(lambda: on_top("E2eFieldActivity"))):
    time.sleep(2)
    shell(f"input tap {view.width // 2} {int(view.height * 0.18)}")
    time.sleep(2)
    typed("before")
    started = recording(True) and control.becomes("picture", "ok")
    time.sleep(2)
    typed("during")
    stopped = recording(False)
    time.sleep(2)
    typed("after")
    shell("input keyevent ENTER")
    check("typing goes on while a recording starts and ends", started and stopped and until(lambda: inside("sent") == "beforeduringafter"), (started, stopped, inside("sent")))
shell("input keyevent HOME")
check("recording again", recording(True) and control.becomes("picture", "ok"), control.state)

# As a pupil could do in Android's settings.
shell("settings put secure enabled_accessibility_services ''")
check("the accessibility service comes back by itself", until(lambda: inside("accessibility"), 20))
check("and the picture with it", control.becomes("picture", "ok"), control.state)

control.send(cmd="show", mode="fullscreen")
control.becomes("shown", "fullscreen")
shown = show(45)
if check("the teacher's screen covers this one", until(held, 20), control.state):
    if not check("with the right picture", until(lambda: max(abs(a - b) for a, b in zip(middle_pixel(), (0xF5, 0x82, 0x1F))) < 12, 15), middle_pixel()):
        print(f"      state {control.state}, sender {'alive' if shown.poll() is None else 'ended'}")
        print(f"      the frame the app shows: {inside('shown_pixel')}")
        for line in shell("dumpsys power | grep -E 'mWakefulness=|mScreenOffTimeout'; dumpsys window | grep -E 'mCurrentFocus|mObscuringWindow';"
                          "dumpsys SurfaceFlinger --list | grep -iE 'goldfish|settings' | head; uiautomator dump /sdcard/ui.xml >/dev/null;"
                          "grep -oE '(text|content-desc)=\"[^\"]+\"' /sdcard/ui.xml | head -12; rm -f /sdcard/ui.xml").splitlines():
            print("      | " + line.strip()[:200])
        # Which windows may not be photographed, and does it end with the recording?
        for line in shell("dumpsys window windows | grep -E 'Window #|SECURE|ecure|isOnScreen=true|mViewVisibility=0x0'; dumpsys sensitive_content_protection_manager 2>&1 | head -20").splitlines()[:70]:
            print("      + " + line.strip()[:200])
        print(f"      still {middle_pixel()}")
        control.send(cmd="pictures", on=False)
        time.sleep(8)
        print(f"      without a recording: {middle_pixel()}, {shell(f'dumpsys activity services {APP} | grep -c CaptureService').strip()} lines about the recording")
        control.send(cmd="pictures", on=True)
shown.kill()
control.send(cmd="show", mode="")
check("and goes away", until(lambda: not inside("locked_page"), 30), control.state)

control.send(cmd="kiosk", packages=[TEST_APP], minutes=5)
check("kiosk", control.becomes("kiosk", [TEST_APP]) and until(lambda: inside("lock_task") == 1), control.state)
# Nobody else opens it here: Chrome closes when it is started twice within a moment, and the start screen is left.
check("its only app opens by itself", until(lambda: on_top(TEST_APP)))
quiet = recording(False)
again = recording(True) and control.becomes("picture", "ok")
time.sleep(2)
check("it stays in front in the kiosk when a recording starts", quiet and again and on_top(TEST_APP) and inside("lock_task") == 1,
      (quiet, again, shell("dumpsys activity activities | grep ResumedActivity")))
control.send(cmd="kiosk", packages=[], minutes=5)
check("kiosk ended", control.becomes("kiosk", []) and until(lambda: inside("lock_task") == 0), control.state)

before = inside("reset_time")
control.send(cmd="reset")
check("reset", until(lambda: inside("reset_time") != before and not inside("resetting"), 120))
check("still connected", not control.ended)
control.process.kill()
time.sleep(8)


def memory():
    return int(re.search(r'data="(\d+) of', shell(f"am broadcast -n {APP}/.E2eReceiver --es do memory"))[1])


# A tablet without the right to record, and every monitor, sends single pictures for hours. A picture has 16 MB and the
# app may use 192 MB, so 30 that are kept are more than it can have.
used = [memory()]
before = shell(f"pidof {APP}").strip()
single = []
for _ in range(30):
    single.append("data=" in shell(f"am broadcast -n {APP}/.E2eReceiver --es do display_pixel --ei display 0"))
    time.sleep(1.2)
used.append(memory())
print(f"note  memory of the app before and after 30 single pictures: {used[0]} MB, {used[1]} MB")
check("30 single pictures do not stay in memory", all(single) and shell(f"pidof {APP}").strip() == before and used[1] - used[0] < 48, (used, single, before, shell(f"pidof {APP}")))
troubles = shell("logcat -d -v time | grep -E '(classroom|pictures) ended:'").strip()
check("neither the connection nor the pictures broke off in between", not troubles, troubles)
check("nobody watches: the recording has ended", "CaptureService" not in shell(f"dumpsys activity services {APP}"))
os.unlink(known.name)
