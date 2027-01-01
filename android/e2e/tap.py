#!/usr/bin/env python3
"""A teacher controls a pupil's tablet and taps where Android itself looks closely at a tap: in the file dialog, which
takes only that of a real finger. And ordinary taps, pulling and typing are as before.

    GUPPY_APK      the test build
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator. The teacher is OpenSSH with an RFB client of a few lines.
"""
import os
import struct
import subprocess
import tempfile
import time

from tablet import APP, Teacher, adb, build_app, check, end, find, nodes, on_top, reset_done, said, say, school_key, set_up, shell, shot, state, until

HERE = os.path.dirname(os.path.abspath(__file__))
LIST = "org.example.list"
ENTRY = "Entry 5"

# Before the setup, which closes the tablet for other apps. Android's settings have a list too, but not for pupils.
app = build_app(tempfile.mkdtemp(), LIST, '<application android:label="List" android:theme="@android:style/Theme.DeviceDefault.Light">'
                '<activity android:name=".ListPage" android:exported="true" /><activity android:name=".EntryPage" /></application>', f"{HERE}/list")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
installed = adb("install", "-r", app)
check("an app with a list", "Success" in installed, installed)

key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
    "classroom.json": {"private_key": private},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
adb("forward", "tcp:47100", "tcp:47100")
teacher = Teacher(key, "e2e-01")
if not check("the teacher is connected", until(lambda: teacher.state, 30)):
    end()


class View:
    """"view control". The pictures are not needed here."""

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

    def press(self, mask, x, y):
        self.write(struct.pack(">BBHH", 5, mask, int(x), int(y)))
        time.sleep(.08)
        self.write(struct.pack(">BBHH", 5, 0, int(x), int(y)))


DIALOG = "documentsui"
FILE = "e2e-datei.txt"


def finger(x, y):
    """A touch of the screen itself. "input tap" does not say that it is a finger on Android 11."""
    for down in (1, 0):
        print("      " + adb("emu", "event", "mouse", str(x), str(y), "0", str(down)).strip(), flush=True)
        time.sleep(.1)


told = 0


def decided():
    """How the taps were carried out since the last question. Clearing the log does not always work, so it is counted."""
    global told
    lines = [line for line in shell("logcat -d -v raw -s GuppyTap:D").splitlines() if " after " in line]
    new, told = lines[told:], len(lines)
    return new


def service():
    """The remote control needs it, and uiautomator puts it to sleep for a moment."""
    return until(lambda: "GuppyAccessibilityService" in shell("dumpsys accessibility | grep -A3 'Bound services'"), 20)


def dialog():
    """Opens it in the folder with the file. Returns where the file stands."""
    shell("input keyevent HOME")
    time.sleep(2)
    shell("am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*' "
          "--eu android.provider.extra.INITIAL_URI content://com.android.externalstorage.documents/document/primary%3ADownload")
    until(lambda: on_top(DIALOG))
    found = []
    until(lambda: found.append(find(FILE)) or found[-1], 30)
    check("the remote control is back", service())
    time.sleep(2)
    return found[-1]


shell("setprop log.tag.GuppyTap DEBUG")
shell(f"echo hallo > /sdcard/Download/{FILE}")
view = View()
size = shell("wm size").split()[-1].split("x")
print(f"      view {view.width}x{view.height}, screen {size}")

say("An ordinary button")
shell(f"am start -n {APP}/.E2eFieldActivity")
until(lambda: on_top("E2eFieldActivity"))
time.sleep(2)
for count in range(1, 11):
    view.press(1, view.width / 2, view.height * .7)
    time.sleep(.4)
until(lambda: state().get("clicks", 0) >= 10)  # on a busy tablet the last tap was still waiting for the others
time.sleep(1)  # and none comes after it
check("ten taps are ten clicks", state().get("clicks") == 10, state().get("clicks"))
how = decided()
print(f"      {how}")
waits = sorted(int(line.split()[-2]) for line in how)
check("by gesture", len(how) == 10 and all(line.startswith("gesture") for line in how), how)
# The search begins when the button goes down, so on an idle tablet the answer is there when it is let go. An app that is
# busy answers later (seen: 174 ms in half of the taps), but would not take the gesture earlier either.
check("at least one is decided at once when the button is let go", waits and waits[0] < 30, how)
check("none waits longer than the 250 ms the app allows", waits and waits[-1] < 250 + 150, how)  # 150: load of this computer
view.press(1, view.width / 2, view.height * .18)  # the field, and at once a word and Enter
for keysym in (*map(ord, "abc"), 0xff0d):
    for down in (1, 0):
        view.write(struct.pack(">BBHI", 4, down, 0, keysym))
check("what is typed right after a tap goes where the tap went", until(lambda: state().get("sent") == "abc", 10), state().get("sent"))
decided()


def pages():
    """How many pages of the app with the list are open."""
    return int(shell(f"dumpsys activity activities | grep -c 'Hist.*{LIST}/'").strip())


say("An entry of an ordinary list")
shell(f"am start -n {LIST}/.ListPage")
until(lambda: on_top("ListPage"))
entry = []
until(lambda: entry.append(find(ENTRY)) or entry[-1], 20)
if check("an app shows its list", entry[-1], said()):
    service()
    time.sleep(2)
    before = pages()
    decided()
    view.press(1, entry[-1].x, entry[-1].y)
    time.sleep(3)
    after = pages()
    how = decided()
    check("a tap opens it, and only once", after == before + 1, (how, before, after))
    print(f"      {how}")
    shot("tap-0-list")
    shell("input keyevent BACK")
    until(lambda: find(ENTRY), 20)
    service()
    time.sleep(2)
    start = find(ENTRY)
    service()
    time.sleep(2)
    decided()
    for step in range(11):
        view.write(struct.pack(">BBHH", 5, 1, start.x, int(start.y - view.height * .02 * step)))
        time.sleep(.03)
    view.write(struct.pack(">BBHH", 5, 0, start.x, int(start.y - view.height * .2)))
    time.sleep(2)
    how = decided()
    moved = [node for node in nodes() if node.words == start.words]
    check("pulling scrolls the list", not moved or moved[0].y < start.y - 50, (start.y, [node.y for node in moved]))
    check("without a tap or a click", not how, how)
    check("and opens nothing", pages() == before)

say("The file dialog")
file = dialog()
if check("the file is in the dialog", file, said()):
    shot("tap-1-dialog")
    # By hand first: this is what a tap has to do.
    finger(file.x, file.y)
    check("a finger chooses the file", until(lambda: not on_top(DIALOG), 8), shell("dumpsys activity activities | grep ResumedActivity"))
    file = dialog()
    decided()
    view.press(1, file.x, file.y)
    check("a tap of the teacher chooses the file", until(lambda: not on_top(DIALOG), 8), shell("dumpsys activity activities | grep ResumedActivity"))
    how = decided()
    check("by one click", len(how) == 1 and how[0].startswith("click short"), how)
    shot("tap-2-after")

    # The button is down over the file when the class is locked. What it finds then lies behind the lock page.
    file = dialog()
    decided()
    view.write(struct.pack(">BBHH", 5, 1, file.x, file.y))
    time.sleep(.3)
    teacher.send(cmd="lock")
    check("locked while the button is down", teacher.becomes("locked", True), teacher.state)
    view.write(struct.pack(">BBHH", 5, 0, file.x, file.y))
    time.sleep(2)
    teacher.send(cmd="unlock")
    check("unlocked", teacher.becomes("locked", False), teacher.state)
    time.sleep(2)
    how = decided()
    check("nothing behind the lock page was clicked", not any(line.startswith("click") for line in how), how)
    file = dialog()
    check("the file is still to be chosen", file, file or said())  # said() would put the remote control to sleep again
    view.press(4, file.x, file.y)
    time.sleep(2)
    shot("tap-3-long")
    how = decided()
    check("by one long click", len(how) == 1 and how[0].startswith("click long"), how)
    check("a long press selects it", any("selected" in word for word in said()) or not on_top(DIALOG), said())
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-800:])
end()
