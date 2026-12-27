#!/usr/bin/env python3
"""A pupil tablet: what is gone after a reset, and what the teacher can do that classroom.py does not try.

    GUPPY_APK      the test build
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator with Chrome. The teacher is OpenSSH.
"""
import http.server
import os
import re
import struct
import subprocess
import tempfile
import threading
import time

from tablet import (APP, Picture, Teacher, adb, boot_count, check, close, end, find, hook, nodes, on_top, reconnect, reset_done, said, say,
                    school_key, set_up, shell, shot, state, until)

CHROME = "com.android.chrome"
SECRET = "geheime-seite"
ORANGE = (245, 130, 31)
key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()
FILES = {
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password"},
    "network.json": {"wifi": {"ssid": "AndroidWifi", "password": ""}},
    "classroom.json": {"private_key": private},
}


class Web(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/html")
        self.send_header("Set-Cookie", f"{SECRET}=1; Max-Age=99999")
        self.end_headers()
        self.wfile.write(f"<title>{SECRET}</title><h1>the website</h1>".encode())

    def log_message(self, *_):
        pass


def connect():
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(8):
        found = Teacher(key, "e2e-01")
        if until(lambda: found.state, 8):
            return found
        found.close()
    return found


def in_browser():
    """How many files of Chrome know the page."""
    return int(shell(f"grep -rl {SECRET} /data/data/{CHROME} 2>/dev/null | wc -l").strip() or 0)


def wallpaper():
    """The picture as Android stores it; nothing while it is the one of the system."""
    return shell("md5sum /data/system/users/0/wallpaper_orig 2>/dev/null").split(" ")[0]


def loudness(command):
    return shell(f"cmd media_session volume --stream 3 {command} 2>&1 || media volume --stream 3 {command}")


def volume():
    # Android 11 does not answer the question of the shell.
    found = re.search(r"volume is (\d+)", loudness("--get")) or re.search(r"STREAM_MUSIC:(?:\n(?!- ).*)*?streamVolume:\s*(\d+)", shell("dumpsys audio"))
    return int(found.group(1)) if found else None


def networks():
    return sorted({line.split()[1] for line in shell("cmd wifi list-networks").splitlines()[1:] if len(line.split()) > 1 and line.split()[0].isdigit()})


set_up(FILES, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
check("every step of it worked", state().get("reset_failures") == [], state().get("reset_failures"))
check("the Wi-Fi of the school is stored", until(lambda: networks() == ["AndroidWifi"], 20), shell("cmd wifi list-networks; cmd wifi status"))

say("What a pupil leaves")
before = wallpaper(), volume(), networks()
print(f"      {before}")
web = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Web)
threading.Thread(target=web.serve_forever, daemon=True).start()
shell(f"echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent {CHROME}")
shell(f"am start -a android.intent.action.VIEW -d http://10.0.2.2:{web.server_port}/{SECRET} {CHROME}")
time.sleep(5)
shell("input keyevent HOME")  # then Chrome writes everything down
check("Chrome remembers a page", until(lambda: in_browser() > 0, 60))
hook("wallpaper")
check("another wallpaper", until(lambda: wallpaper() not in ("", before[0])), wallpaper())
loudness("--set 15")
check("louder", volume() == 15, loudness("--get") + shell("dumpsys audio | grep -A8 STREAM_MUSIC | head -20"))
shell("cmd wifi add-network Hotspot open")
check("a network of their own", "Hotspot" in networks(), networks())
# Nobody but the app may switch the Wi-Fi of a pupil tablet from Android 13 on, so this needs an admin.
hook("admin")
shell("svc wifi disable")
check("the Wi-Fi is off", until(lambda: "Wifi is disabled" in shell("cmd wifi status"), 15), shell("cmd wifi status")[:300])


def open_text(answer):
    """Android asks which app opens a text file. The answer is "Just once" or "Always"."""
    shell("input keyevent HOME; am start -a android.intent.action.VIEW -t text/plain -d content://media/external/file/1")
    if not until(lambda: on_top("ResolverActivity"), 10):
        return False
    viewer = next((node for node in nodes() if any("HTML" in word for word in node.words)), None)
    if viewer:
        shell(f"input tap {viewer.x} {viewer.y}")
        time.sleep(2)
    button = on_top("ResolverActivity") and find(answer, answer.upper())
    if button:
        shell(f"input tap {button.x} {button.y}")
        time.sleep(3)
    shell("input keyevent HOME")
    return bool(button)


check("nobody has chosen an app for good", hook("choices") == "[]", hook("choices"))
check("a text file opens just once", open_text("Just once"), said())
check("that is not for good", hook("choices") == "[]", hook("choices"))
check("a text file opens always with one app", open_text("Always"), said())
check("the admin is told", "HTML" in hook("choices"), hook("choices"))
last = state().get("reset_time")
hook("reset")
check("the reset ran", until(lambda: state().get("reset_time") != last and reset_done(), 180), state())
check("the history of the browser is gone", in_browser() == 0, shell(f"grep -rl {SECRET} /data/data/{CHROME}"))
check("the choice stays, and the admin still sees it", "HTML" in hook("choices"), hook("choices"))
check("the wallpaper is the one from before", wallpaper() == before[0], (wallpaper(), before))
check("the volume too", volume() == before[1], (volume(), before))
check("only the Wi-Fi of the school is left", networks() == ["AndroidWifi"], networks())
check("and it is on", until(lambda: "Wifi is enabled" in shell("cmd wifi status"), 10), shell("cmd wifi status")[:300])
check("and connected", until(lambda: "AndroidWifi" in shell("cmd wifi status"), 60), shell("cmd wifi status")[:300])

say("Signs")
teacher = connect()
if not check("the teacher is connected", teacher.state):
    end()
shell(f"am start -n {CHROME}/com.google.android.apps.chrome.Main")
check("the pupil works in an app", until(lambda: on_top(CHROME)))
teacher.send(cmd="pictures", on=True)
check("the pupil is watched", teacher.becomes("picture", "ok", 40), teacher.state)
time.sleep(2)
check("and stays in the app", on_top(CHROME), shell("dumpsys activity activities | grep ResumedActivity"))
shell("input keyevent HOME")
time.sleep(2)
screen = Picture()
density = int(re.findall(r"\d+", shell("wm density"))[-1]) / 160
shot("pupil-1-note")


def overlays():
    """The windows of the app above everything: left, top, right, bottom."""
    found = []
    for block in shell("dumpsys window windows").split("Window #")[1:]:
        if "ty=ACCESSIBILITY_OVERLAY" in block or "ty=2032" in block:
            frame = re.search(r"\bm?[fF]rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", block)
            if frame:
                found.append(tuple(map(int, frame.groups())))
    return found


def touch(x, y):
    shell(f"input tap {int(x)} {int(y)}")
    time.sleep(1)


print(f"      {overlays()}")
if overlays():
    left, top, right, bottom = overlays()[0]
    touch((left + right) / 2, (top + bottom) / 2)  # the note
shot("pupil-2-signs")
print(f"      {overlays()}")
if overlays():
    left, top, right, bottom = overlays()[0]
    y = top + 70 * density
    while not teacher.state.get("sign") and y < bottom:
        touch((left + right) / 2, y)
        y += 24 * density
if check("a touch on the note, then on a sign: the teacher sees it", teacher.state.get("sign"), teacher.state):
    print(f"      {teacher.state['sign']}")
    teacher.send(cmd="clear-sign")
    check("and takes it away", teacher.becomes("sign", ""), teacher.state)
shell("input keyevent HOME")

say("Gestures")


class View:
    """"view control" as an RFB client. The pictures are not needed here."""

    def __init__(self):
        self.process = subprocess.Popen([*teacher.process.args, "view", "control"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
        self.exact(12)
        self.write(b"RFB 003.008\n")
        self.exact(self.exact(1)[0])
        self.write(b"\x01")
        self.exact(4)
        self.write(b"\x01")
        self.width, self.height = struct.unpack(">HH", self.exact(4))
        self.exact(16)
        self.exact(struct.unpack(">I", self.exact(4))[0])

    def exact(self, count):
        return self.process.stdout.read(count)

    def write(self, data):
        self.process.stdin.write(data)
        self.process.stdin.flush()

    def pointer(self, mask, x, y):
        self.write(struct.pack(">BBHH", 5, mask, int(x), int(y)))


view = View()
shell(f"am start -n {APP}/.E2eFieldActivity")
check("the test page is open", until(lambda: on_top("E2eFieldActivity")))
time.sleep(2)
x, y = view.width * .9, view.height * .5
view.pointer(4, x, y)
time.sleep(.1)
view.pointer(0, x, y)
check("the right button is a long press", until(lambda: state().get("holds") == 1, 10), state().get("holds"))
for step in range(11):
    view.pointer(1, x, y + view.height * .02 * step)
    time.sleep(.03)
view.pointer(0, x, y + view.height * .2)
check("pulling the mouse is a swipe", until(lambda: state().get("swiped", 0) > view.height * .1, 10), (state().get("swiped"), view.height))
view.process.kill()
shell("input keyevent HOME")

say("The teacher's screen as a window")


def show(seconds):
    """All orange, as an RFB server over the SSH connection."""
    process = subprocess.Popen([*teacher.process.args, "view", "show"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)

    def write(data):
        process.stdin.write(data)
        process.stdin.flush()

    write(b"RFB 003.008\n")
    process.stdout.read(12)
    write(b"\x01\x01")
    process.stdout.read(1)
    write(b"\0\0\0\0")
    process.stdout.read(1)
    width, height = 320, 200
    write(struct.pack(">HH", width, height) + bytes([32, 24, 0, 1, 0, 255, 0, 255, 0, 255, 16, 8, 0, 0, 0, 0]) + struct.pack(">I", 3) + b"e2e")
    frame = struct.pack(">BBHHHHHi", 0, 0, 1, 0, 0, width, height, 0) + bytes([ORANGE[2], ORANGE[1], ORANGE[0], 0]) * (width * height)

    def send():
        try:
            for _ in range(int(seconds * 2)):
                write(frame)
                time.sleep(.5)
        except (OSError, ValueError):
            pass

    threading.Thread(target=send, daemon=True).start()
    return process


def orange():
    """Where the picture of the teacher stands, on the line a quarter of the way down."""
    picture = Picture()
    line = [x for x in range(0, picture.width, 8) if close(picture.at(x, picture.height * .25), ORANGE, 16)]
    return (line[0], line[-1], picture.width) if line else None


check("nothing orange before", orange() is None, orange())
teacher.send(cmd="show", mode="window")
showing = show(60)
check("the state says it", teacher.becomes("shown", "window"), teacher.state)
if check("the window is there", until(orange, 20)):
    left, right, width = orange()
    check("on the right, and beside it the tablet stays free", left > width * .4 and right > width * .9, (left, right, width))
    shot("pupil-3-window")
    check("the tablet is not locked", not state().get("locked_page"))
    print(f"      {overlays()}")
    # The cross in the bar above the picture, at its right end.
    window = max(overlays(), key=lambda it: it[2] - it[0], default=(0, 0, 0, 0))
    touch(window[2] - 24 * density, window[1] + 24 * density)
    if not check("the pupil can close it", teacher.becomes("shown", "", 10), teacher.state):
        shot("pupil-4-window-stays")
        teacher.send(cmd="show", mode="off")
    check("then it is gone", until(lambda: orange() is None, 10), orange())
showing.kill()

say("Without the right to record")
teacher.send(cmd="pictures", on=False)
until(lambda: "CaptureService" not in shell(f"dumpsys activity services {APP}"), 20)
shell(f"cmd appops set {APP} PROJECT_MEDIA ignore")
teacher.send(cmd="pictures", on=True)
check("pictures come from the accessibility service", teacher.becomes("picture", "ok", 40), teacher.state)
print("      in front: " + shell("dumpsys activity activities | grep -m1 ResumedActivity").strip())
shot("pupil-5-no-recording")
check("nothing asks the pupil", on_top("HomeActivity"), shell("dumpsys activity activities | grep -m1 ResumedActivity"))
shell(f"cmd appops set {APP} PROJECT_MEDIA allow")
shell("input keyevent BACK; input keyevent HOME")

say("Restart from the classroom")
boot = boot_count()
teacher.send(cmd="power", action="reboot")
if check("the tablet restarts", until(lambda: "device" not in adb("devices").split("\n", 1)[-1], 60), adb("devices")):
    adb("wait-for-device")
    check("and is there again", until(lambda: boot_count() == boot + 1, 240), boot_count())
    reconnect(boot + 1)
    check("after a reset", until(reset_done, 240), state())

say("A kiosk for good, from android.json")
hook("remove")
time.sleep(3)
set_up({**FILES, "android.json": {"kiosk": {"enabled": True, "packages": [CHROME]}}}, os.environ["GUPPY_APK"])


def held():
    """Only the kiosk app opens."""
    if not until(lambda: reset_done() and state().get("lock_task") == 1, 180):
        return False
    shell("input keyevent HOME; am start -a android.settings.SETTINGS")
    time.sleep(3)
    closed = not on_top("settings")
    shell(f"am start -n {CHROME}/com.google.android.apps.chrome.Main")
    return closed and until(lambda: on_top(CHROME), 20)


check("holds after the setup", held(), state())
shot("pupil-6-kiosk")
boot = boot_count()
subprocess.run(["adb", "reboot"], check=False, timeout=60)
time.sleep(15)
adb("wait-for-device")
until(lambda: boot_count() > boot, 240)
reconnect(boot + 1)
check("and after a restart", held(), state())
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])
end()
