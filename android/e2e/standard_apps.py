#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""A school without android.json: the tablet loads the whole standard list by itself, every app stands on the start screen
and opens from there, and Brave opens a page.

    GUPPY_APK       the test build
    GUPPY_OUT       directory for screenshots and logs (default: e2e-out)

For a fresh emulator with internet. Loads the real files from F-Droid and GitHub, about 2 GB, so it is not for every
change.
"""
import http.server
import json
import math
import os
import pathlib
import re
import struct
import tempfile
import threading
import time
import urllib.request
import wave

from tablet import APP, adb, check, end, find, hook, nodes, on_top, reset_done, said, say, set_up, shell, shot, state, until

BRAVE, MUSIC = "com.brave.browser", "org.fossify.musicplayer"
LARGE = "dev.daijro.honeydew"
TUBE = "com.github.libretube"
CAPCRAFT = "io.github.artcraftandroid.capcraft"
LATER = {LARGE, "io.github.artcraftandroid.procraft"}      # 800 and 330 MB, they come after the others
STUDIOS = (LARGE, *(f"io.github.artcraftandroid.{name}" for name in ("tooncraft", "procraft", "capcraft")))
SOURCE = pathlib.Path(__file__).resolve().parents[1] / "app/src/main/java/io/github/wi_wissen/goldfish/apps/StandardApps.kt"
# Name of the app: what came with the tablet for the same. It stays beside ours.
STANDARD = {
    BRAVE: (),
    "org.localsend.localsend_app": (),
    MUSIC: ("com.google.android.apps.youtube.music", "com.android.music"),
    TUBE: ("com.google.android.youtube",),
    "org.fossify.gallery": ("com.google.android.apps.photos", "com.android.gallery3d"),
    "org.fossify.documents": (),
    "org.fossify.camera": (),
    "org.fossify.clock": ("com.google.android.deskclock", "com.android.deskclock"),
    "org.fossify.calendar": ("com.google.android.calendar", "com.android.calendar"),
    "org.fossify.math": ("com.google.android.calculator", "com.android.calculator2"),
    "org.fossify.notes": ("com.google.android.keep",),
    "io.github.artcraftandroid.tooncraft": (),
    "io.github.artcraftandroid.procraft": (),
    "io.github.artcraftandroid.capcraft": (),
    LARGE: (),
}

# Where nobody has arranged anything (apps/StartPreset.kt). The others are in "All apps".
START = {BRAVE} | {f"org.fossify.{name}" for name in ("camera", "gallery", "clock", "calendar", "math", "notes")}


def fooled():
    """The emulator has no ARM processor and translates Honeydew. On the way "is there an exception?" gets the answer yes and
    "which?" the answer none, and the app ends itself. The same without Guppy, on Android 11, 14 and 16. A tablet translates
    nothing, so this one end is only told; whether the app runs there is line L in docs/DEVICE-TEST.md."""
    return "Expected an exception after ExceptionCheck" in shell("logcat -d -s RustStdoutStderr")


translated = False      # Honeydew has ended in this way


def capcraft_end(report):
    """CapCraft ends itself in the emulator while it loads its own library: always the same null pointer in the same thread, in
    translated code. The same without Guppy, on Android 11 and 16. Only exactly this end is told, any other counts."""
    return (f">>> {CAPCRAFT} <<<" in report and "name: DefaultDispatch " in report
            and re.search(r"signal 11 \(SIGSEGV\), code 1 \(SEGV_MAPERR\), fault addr 0x0*8\s", report)
            and re.search(r"#00 pc \w+  (?:/memfd:exec|<anonymous:)", report))


def crashes():
    """The reports of ended programs, one by one."""
    return re.split(r"(?=\*\*\* \*\*\* \*\*\*|FATAL EXCEPTION)", shell("logcat -d -b crash -v brief"))


class Web(http.server.BaseHTTPRequestHandler):
    asked = []

    def do_GET(self):
        Web.asked.append(self.path)
        self.send_response(200)
        self.send_header("Content-Type", "text/html")
        self.end_headers()
        self.wfile.write(b"<title>e2e</title><h1>the website</h1>")

    def log_message(self, *_):
        pass


def updates():
    found = re.search(r'data="(.*)"', shell(f"am broadcast -n {APP}/.E2eAppsReceiver --es do state"), re.S)
    try:
        return json.loads(found[1]) if found else {}
    except ValueError:
        return {}


def there():
    return {line.removeprefix("package:") for line in shell("pm list packages --user 0").split()}


def swipe(left):
    shell(f"input swipe {width * (4 if left else 1) // 5} {height // 3} {width * (1 if left else 4) // 5} {height // 3} 200")
    time.sleep(1.5)


def finger(x, y):
    """At the touchscreen of the emulator. The file app of Android 11 ignores "input tap", which is no finger to it."""
    for down in (1, 0):
        adb("emu", "event", "mouse", str(x), str(y), "0", str(down))
        time.sleep(0.1)


def in_list(name):
    """Where "All apps" has it. It opens with the search, so the name is typed there."""
    shell("input keyevent HOME")
    time.sleep(2)
    entry = until(lambda: find("All apps"), 10) and find("All apps")
    if not entry:
        return []
    shell(f"input tap {entry.x} {entry.y}")
    time.sleep(3)
    shell("input text '" + name.replace(" ", "%s") + "'")
    time.sleep(3)
    found = sorted((it for it in nodes() if name in it.words), key=lambda it: it.y)
    return found[1:] if len(found) > 1 else found       # the field itself is the uppermost


def icons(name):
    """Where the start screen has this name: the dock, then page after page. The camera of the maker is called the same."""
    shell("input keyevent HOME")
    time.sleep(2)
    for _ in range(4):
        found = [it for it in nodes() if name in it.words and 0 <= it.x < width]
        if found:
            return found
        swipe(left=True)
    return []


def opens(package, name, where=None):
    """By a touch on its icon."""
    where = where or icons
    for number in range(len(where(name))):
        target = where(name)[number:number + 1]
        if target:
            shell(f"input tap {target[0].x} {target[0].y}")
            if until(lambda: on_top(package), 30):
                return True
    return False


web = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Web)
threading.Thread(target=web.serve_forever, daemon=True).start()

say("The addresses for tablets with another processor")
source = SOURCE.read_text(encoding="utf-8")
base = re.search(r'"(https://github\.com/brave/\S+/)"', source)[1]
for name in re.findall(r'"(Brave\w+\.apk)"', source):
    try:
        with urllib.request.urlopen(urllib.request.Request(base + name, method="HEAD"), timeout=60) as answer:
            check(f"{name} is there", answer.status == 200, answer.status)
    except OSError as error:
        check(f"{name} is there", False, error)

say("Setup with the standard list, and Honeydew as a school asks for it")
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"}, "android.json": {"extra": ["music-studio"]}}, os.environ["GUPPY_APK"], standard=True)
check("the first reset is done", until(reset_done, 180), state())
width, height = map(int, re.search(r"cur=(\d+)x(\d+)", shell("dumpsys window displays")).groups())
before = state().get("reset_time")
begun = time.monotonic()
came = there()
complete = until(lambda: updates().get("running") is False and set(STANDARD) - LATER <= there(), 1500)
now = updates()
check("the tablet has loaded every app of the standard list but the large ones", complete, (sorted(set(STANDARD) - LATER - there()), now, shell("logcat -d -s Guppy:* | tail -30")))
print(f"note  after {time.monotonic() - begun:.0f} s: {now.get('results')}")
check("and no other", set(now.get("results", {})) - {APP} == set(STANDARD) - LATER, now)
check("each of them without a fault", set(now.get("results", {}).values()) <= {"UPDATED", "CURRENT"}, now)
twins = {twin for those in STANDARD.values() for twin in those}
check("nobody has used the tablet, so it resets once more by itself", until(lambda: state().get("reset_time") != before and reset_done(), 240), state())
check("the apps of the tablet for the same stay beside ours", twins & came == twins & there(), sorted(twins & (came ^ there())))
check("the large apps come by themselves, too", until(lambda: LATER <= there(), 1200), (updates(), shell("df -h /data"), shell("logcat -d -s Guppy:* | tail -30")))
print(f"note  after {time.monotonic() - begun:.0f} s: {updates().get('large')}; {shell('df -h /data').splitlines()[-1:]}")
check("only Chrome is hidden, for Brave", "com.android.chrome" not in there())

say("The start screen")
shell("input keyevent HOME")
time.sleep(3)
shot("standard-start")
for package in (MUSIC, TUBE):  # only for a look
    name = hook("label", f"--es package {package}")
    where, said_so = (icons, "stands on the start screen") if package in START else (in_list, 'is in "All apps"')
    if check(f"{name} ({package}) {said_so}", where(name), said()):
        opened = opens(package, name, where)
        if package == LARGE:
            time.sleep(5)
            translated = fooled()
            if translated:
                print("note  the emulator's translator of ARM code has ended Honeydew", flush=True)
                continue
        check("  and opens from there", opened, (shell("dumpsys activity activities | grep -m1 ResumedActivity"), said()))
        time.sleep(3)
        shot(f"standard-{package.rsplit('.', 1)[-1]}")
        if package in STUDIOS:      # they unpack something at the first start
            time.sleep(25)
            if package == CAPCRAFT and not on_top(package) and any(map(capcraft_end, crashes())):
                print("note  CapCraft has ended itself, as it does in the emulator without Guppy, too", flush=True)
                continue
            check("  and is still there after half a minute", on_top(package), said())
            shot(f"standard-{package.rsplit('.', 1)[-1]}-later")
            print("note ", package, shell(f"du -sh /sdcard/Android/data/{package} 2>/dev/null").split(), said())

say("YouTube")
# In German, which can be asked for a single app from Android 13 on. Whether YouTube answers a computer center is not ours.
if int(shell("getprop ro.build.version.sdk")) >= 33:
    shell(f"am force-stop {TUBE}; cmd locale set-app-locales {TUBE} --user 0 --locales de-DE")
if check("LibreTube opens", opens(TUBE, "LibreTube", in_list), said()):
    time.sleep(20)
    check("  and asks for nothing", on_top(TUBE), said())
    print("note ", said())
    shot("standard-libretube-later")
shell("input keyevent HOME; am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'https://www.youtube.com/watch?v=jNQXAC9IVRw'")
# Since Android 12 an app gets the links of its own website, so Google's stands before the browser where the tablet has it.
check("a link to YouTube opens in Brave or Google's app, without a question", until(lambda: on_top(BRAVE) or on_top("com.google.android.youtube"), 30), (shell("dumpsys activity activities | grep -m1 ResumedActivity"), said()))
shell("am force-stop com.google.android.youtube")  # seconds later it can hand the link on to Brave, which then lies over the start screen

say("Music")
# From "Downloads" Fossify's player opens no song, see line K in docs/DEVICE-TEST.md.
song = pathlib.Path(tempfile.mkdtemp()) / "song.wav"
with wave.open(str(song), "wb") as file:
    file.setnchannels(1)
    file.setsampwidth(2)
    file.setframerate(8000)
    file.writeframes(b"".join(struct.pack("<h", int(8000 * math.sin(number / 3))) for number in range(8000 * 60)))
adb("push", str(song), "/sdcard/Music/song.wav")
shell("content call --uri content://media --method scan_volume --arg external_primary")
row = []
until(lambda: row.append(re.search(r"_id=(\d+)", shell("content query --uri content://media/external/audio/media --projection _id:title | grep song"))) or row[-1], 20)
if check("Android knows the song", row[-1]):
    # A fault of the player, on Android 11 and 16: it plays a file only if it was opened itself since the file came
    # (docs/DEVICE-TEST.md, line K).
    shell(f"am force-stop {MUSIC}")
    check("the player opens", opens(MUSIC, "Music Player", in_list), said())
    time.sleep(10)
    shell("input keyevent HOME")
    song = None
    for _ in range(8):      # on Android 11 it sometimes keeps a folder from uiautomator that is on the screen, until it starts anew
        shell("am force-stop com.google.android.documentsui; am force-stop com.android.documentsui")
        shell("am start -a android.intent.action.VIEW -t vnd.android.document/root -d content://com.android.externalstorage.documents/root/primary")
        folder = until(lambda: find("Music"), 12) and find("Music")
        if folder:
            time.sleep(3)
            folder = find("Music") or folder
            finger(folder.x, folder.y)
            song = until(lambda: find("song.wav"), 12) and find("song.wav")
            if song:
                break
    if check('"song.wav" is in the folder Music of the file app', song, said()):
        finger(song.x, song.y)
    check("a song from the folder Music plays", until(lambda: re.search(r"state=PLAYING|state=3\b|PlaybackState \{state=3", shell("dumpsys media_session")) and on_top(MUSIC), 30),
          (shell("dumpsys activity activities | grep -m1 ResumedActivity"), shell("dumpsys media_session | grep -E 'package=|state='"), said()))
    shot("standard-music")
    shell(f"am force-stop {MUSIC}")

say("The browser")
page = f"/{time.time():.2f}"
shell(f"am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'http://10.0.2.2:{web.server_port}{page}'")
check("a link opens in Brave, without a question", until(lambda: on_top(BRAVE), 60), said())
for _ in range(6):      # it greets everybody whose data are empty, with one or two pages
    if until(lambda: page in Web.asked, 10):
        break
    shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null")
    button = re.search(r'resource-id="[^"]*:id/onboarding_(?:later|continue|start_browsing)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',
                       shell("cat /sdcard/ui.xml"))
    if button:
        left, top, right, bottom = map(int, button.groups())
        shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
check("and the page is there", page in Web.asked and until(lambda: find("the website"), 30), (said(), Web.asked))
shot("standard-page")

# The emulator has no ARM processor. Android 11 there translates the ARM code of an app and gives up at some instructions, in
# the translator itself. No tablet has it, so this alone is only told. Everything else counts.
reports = crashes()
translator = [it for it in reports if re.search(r"#00 .*tgkill.*\n.*#01 .*/libndk_translation\.so", it) and "wi_wissen" not in it]
for it in translator:
    print("      the emulator's translator of ARM code gave up:", re.findall(r">>> (\S+) <<<", it), flush=True)
real = "".join(it for it in reports if it not in translator and not capcraft_end(it) and not (translated and f">>> {LARGE} <<<" in it))
check("nothing has crashed", not any(name in real for name in ("wi_wissen", *STANDARD)),
      (sorted(set(re.findall(r">>> (\S+) <<<|Process: ([\w.:]+)", real))), real[:2200]))
end()
