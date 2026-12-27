#!/usr/bin/env python3
"""A teacher controls a pupil's tablet and taps where Android itself looks closely at a tap: in the file dialog.

    GUPPY_APK      the test build
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator. The teacher is OpenSSH with an RFB client of a few lines.
"""
import os
import struct
import subprocess
import tempfile
import time

from tablet import APP, Teacher, adb, check, end, find, on_top, reset_done, said, say, school_key, set_up, shell, shot, state, until

key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password"},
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


def service():
    """The remote control needs it, and uiautomator puts it to sleep for a moment."""
    return until(lambda: "GuppyAccessibilityService" in shell("dumpsys accessibility | grep -A3 'Bound services'"), 20)


def dialog():
    """Opens it in the folder with the file. Returns where the file stands."""
    shell("input keyevent HOME; am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*' "
          "--eu android.provider.extra.INITIAL_URI content://com.android.externalstorage.documents/document/primary%3ADownload")
    until(lambda: on_top(DIALOG))
    found = []
    until(lambda: found.append(find(FILE)) or found[-1], 30)
    check("the remote control is back", service())
    time.sleep(2)
    return found[-1]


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
time.sleep(1)
check("ten taps are ten clicks", state().get("clicks") == 10, state().get("clicks"))

say("The file dialog")
file = dialog()
if check("the file is in the dialog", file, said()):
    shot("tap-1-dialog")
    # By hand first: this is what a tap has to do.
    shell(f"input tap {file.x} {file.y}")
    check("a finger chooses the file", until(lambda: not on_top(DIALOG), 8), shell("dumpsys activity activities | grep ResumedActivity"))
    file = dialog()
    view.press(1, file.x, file.y)
    check("a tap of the teacher chooses the file", until(lambda: not on_top(DIALOG), 8), shell("dumpsys activity activities | grep ResumedActivity"))
    shot("tap-2-after")
    file = dialog()
    view.press(4, file.x, file.y)
    time.sleep(2)
    shot("tap-3-long")
    check("a long press selects it", find("1 selected") or not on_top(DIALOG), said())
print(shell("logcat -d -v time | grep -iE 'documentsui|tooltype|InputInjector' | tail -30"))
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-800:])
end()
