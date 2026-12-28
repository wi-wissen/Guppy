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

from tablet import (APP, OUT, Picture, Teacher, adb, boot_count, build_app, check, close, end, find, hook, nodes, on_top, reconnect, reset_done, said, say,
                    school_key, sees, set_up, shell, shot, state, tap, until)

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
    # It may notify, and pupils see that. The address belongs to nobody, the app is installed already.
    "android.json": {"apps": [{"package": "org.example.opener", "source": "https://opener.example/app.apk", "signer": "ab" * 32, "notifications": True}]},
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


ASKING = "org.example.asking"


def asking_app():
    """An app that asks for the camera as soon as it opens."""
    folder = tempfile.mkdtemp()
    os.makedirs(f"{folder}/src")
    with open(f"{folder}/src/Main.java", "w", encoding="utf-8") as f:
        f.write(f"""package {ASKING};
            public class Main extends android.app.Activity {{
                protected void onCreate(android.os.Bundle b) {{ super.onCreate(b); if (b == null) requestPermissions(new String[] {{"android.permission.CAMERA"}}, 1); }}
            }}""")
    return build_app(folder, ASKING, '<uses-permission android:name="android.permission.CAMERA" /><application android:label="Asking"><activity android:name=".Main" '
                     'android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" />'
                     "</intent-filter></activity></application>", f"{folder}/src")


OPENER = "org.example.opener"


def opener_app():
    """An app with a button that leads to a page of Android's settings, in its own window as apps do it."""
    folder = tempfile.mkdtemp()
    os.makedirs(f"{folder}/src")
    with open(f"{folder}/src/Main.java", "w", encoding="utf-8") as f:
        f.write(f"""package {OPENER};
            public class Main extends android.app.Activity {{
                protected void onCreate(android.os.Bundle b) {{
                    super.onCreate(b);
                    android.widget.Button button = new android.widget.Button(this);
                    button.setAllCaps(false);
                    button.setText("To the settings");
                    button.setOnClickListener(v -> startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:{OPENER}"))));
                    android.widget.LinearLayout page = new android.widget.LinearLayout(this);
                    page.setGravity(android.view.Gravity.CENTER);
                    page.addView(button);
                    setContentView(page);
                    android.app.NotificationManager notices = getSystemService(android.app.NotificationManager.class);
                    notices.createNotificationChannel(new android.app.NotificationChannel("words", "Words", android.app.NotificationManager.IMPORTANCE_DEFAULT));
                    notices.notify(1, new android.app.Notification.Builder(this, "words").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Words of the opener")
                        .setAutoCancel(true).setContentIntent(android.app.PendingIntent.getActivity(this, 0, getPackageManager().getLaunchIntentForPackage("{OPENER}"),
                            android.app.PendingIntent.FLAG_IMMUTABLE)).build());
                }}
            }}""")
    return build_app(folder, OPENER, '<uses-permission android:name="android.permission.POST_NOTIFICATIONS" /><application android:label="Opener"><activity android:name=".Main" android:exported="true"><intent-filter>'
                     '<action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity></application>', f"{folder}/src")


def from_all_apps(name):
    shell("input keyevent HOME")
    time.sleep(2)
    tap("All apps")
    time.sleep(2)
    shell(f"input text {name}")
    time.sleep(3)
    found = sorted((it for it in nodes() if name in it.words), key=lambda it: it.y)
    if check(f"{name} is in \"All apps\"", found, said()):
        shell(f"input tap {found[-1].x} {found[-1].y}")


def comes_back():
    """In front, and not only for the moment before somebody is led away."""
    came = until(lambda: on_top(f"{OPENER}/"), 15) and not time.sleep(3) and on_top(f"{OPENER}/")
    if not came:
        print("     ", shell("logcat -d -v time -s Guppy:I | tail -8").strip().replace("\n", "\n      "), flush=True)
    return came


def opens_again(how, waits):
    """The page of the settings lies in the window of the app and would come with it every time."""
    in_front = lambda: shell("dumpsys activity activities | grep -m1 ResumedActivity")
    from_all_apps("Opener")
    check(f"{how}: an app opens", comes_back(), in_front())
    time.sleep(waits)
    tap("To the settings")
    check("its page of the settings leads to the start screen", until(lambda: on_top("HomeActivity"), 10), in_front())
    from_all_apps("Opener")
    check("and the app opens again", comes_back(), in_front())
    tap("To the settings")
    until(lambda: on_top("HomeActivity"), 10)
    def noted():
        shell("cmd statusbar expand-notifications")  # the way to the start screen, still going on, closes it again
        time.sleep(3)
        return find("Words of the opener") or find("Opener")  # folded, Android only shows the name of the app

    note = noted() or noted() or noted()
    if check("its notification is there", note, said()):
        shell(f"input tap {note.x} {note.y}")
    time.sleep(6)
    check("which leads to no settings", "com.android.settings" not in in_front(), in_front())
    print("note  from a notification:", in_front().splitlines()[0].strip())
    shell("cmd statusbar collapse")
    from_all_apps("Opener")
    check("after a notification too", comes_back(), in_front())
    hook("kiosk", f"--es package {OPENER}")
    check("a kiosk with this one app shows it", comes_back(), in_front())
    tap("To the settings")
    time.sleep(5)  # opened a moment ago, it may start anew by itself
    check("its page of the settings goes there too", "com.android.settings" not in in_front(), in_front())
    if not on_top(f"{OPENER}/"):
        tap("Opener")
    check("and it opens again there", comes_back(), (in_front(), said()))
    hook("kiosk_end")
    shell(f"am force-stop {OPENER}; input keyevent HOME")  # its notification goes with it
    time.sleep(3)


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


MARK = "e2espur"
CALENDAR = "content://com.android.calendar/calendars"
# What several apps share lies outside of them: how to leave a trace there, and how to look for it. The tests run as root.
STORES = {
    "contacts": ("content insert --uri content://com.android.contacts/raw_contacts --bind sync1:s:" + MARK,
                 "content query --uri content://com.android.contacts/raw_contacts --projection sync1"),
    "the call list": (f"content insert --uri content://call_log/calls --bind number:s:5550199 --bind name:s:{MARK} --bind type:i:2 --bind date:l:1",
                      "content query --uri content://call_log/calls --projection name:number"),
    "the calendar": (f"content insert --uri '{CALENDAR}?caller_is_syncadapter=true&account_name={MARK}&account_type=LOCAL' --bind account_name:s:{MARK} "
                     f"--bind account_type:s:LOCAL --bind name:s:{MARK} --bind calendar_displayName:s:{MARK} --bind ownerAccount:s:{MARK} "
                     "--bind calendar_access_level:i:700 --bind visible:i:1 --bind sync_events:i:1",
                     f"content query --uri {CALENDAR} --projection name"),
    "the dictionary": (f"content insert --uri content://user_dictionary/words --bind word:s:{MARK} --bind frequency:i:250 --bind appid:i:0",
                       "content query --uri content://user_dictionary/words --projection word"),
    "blocked numbers": ("content insert --uri content://com.android.blockednumber/blocked --bind original_number:s:5550198",
                        "content query --uri content://com.android.blockednumber/blocked --projection original_number"),
    "the list of downloads": (lambda: hook("download", f"--es text {MARK}"),  # as an app does it; Android refuses the shell
                              "content query --uri content://downloads/all_downloads --projection title"),
    "the list of pictures": (f"echo x > /sdcard/Pictures/{MARK}.jpg; content call --uri content://media --method scan_volume --arg external_primary",
                             "content query --uri content://media/external/file --projection _display_name"),
}


CALLS = "/data/data/com.android.providers.contacts/databases/calllog.db"


def finds(store):
    """Whether the trace is there, and what the store says."""
    said = shell(STORES[store][1])
    if store == "the call list":  # also the file itself, which may be missing after the reset
        said += shell(f"[ -f {CALLS} ] && sqlite3 {CALLS} 'SELECT name, number FROM calls;' 2>&1")
    return any(it in said for it in (MARK, "5550198", "5550199")), said


def keyboard_shown():
    return "mInputShown=true" in shell("dumpsys input_method")


def keyboard_comes():
    """Seconds from the touch into the password of the device setup until the keyboard is there; None: not at all."""
    shell("input keyevent HOME")
    time.sleep(1)
    shell(f"am start -n {APP}/.AdminActivity")
    if not until(lambda: on_top("AdminActivity"), 20) or not until(lambda: find("Admin password"), 20):
        return None
    field = find("Admin password")
    began = time.monotonic()
    shell(f"input tap {field.x} {field.y}")
    return round(time.monotonic() - began, 1) if until(keyboard_shown, 40) else None


def files_app():
    return next((name for name in ("com.google.android.documentsui", "com.android.documentsui") if name in shell("pm list packages documentsui")), None)


adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
installed = adb("install", "-r", asking_app())
check("an app that asks for the camera", "Success" in installed, installed)
installed = adb("install", "-r", opener_app())
check("an app that opens a page of the settings", "Success" in installed, installed)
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
left = []
for store, (leave, look) in STORES.items():
    answer = leave() if callable(leave) else shell(leave)
    there, said_ = finds(store)
    if not there and store == "the call list":  # Android 11 takes the entry without a word, but does not keep it
        answer += shell(f"sqlite3 {CALLS} \"INSERT INTO calls (number, name, type, date, duration, new) VALUES ('5550199', '{MARK}', 2, 1, 1, 0);\" 2>&1")
        there, said_ = finds(store)
    if there:
        left.append(store)
    elif "Could not find provider" in said_ or "No result" not in said_ and "Error" in said_:
        print(f"note  {store}: not on this version: {(answer + said_).strip()[:200]}")
    else:
        check(f"a trace in {store}", False, answer[-400:] + said_[:400])  # after its help Android says why
print(f"      traces in: {', '.join(left)}")
check("the stores every Android has are among them", {"contacts", "the calendar", "the dictionary", "the list of pictures"} <= set(left), left)
documents = files_app()
shell(f"mkdir -p /data/data/{documents}/files; echo x > /data/data/{documents}/files/{MARK}; pm grant {CHROME} android.permission.CAMERA")
granted = "android.permission.CAMERA: granted=true"
keyboard = shell("settings get secure default_input_method").split("/")[0].strip()
took = keyboard_comes()
shot("pupil-0-keyboard-before")
print(f"      {keyboard} after {took} s, language and that of the tablet: {hook('keyboard')}")
shell(f"mkdir -p /data/data/{keyboard}/files; echo x > /data/data/{keyboard}/files/{MARK}")
check("the keyboard has something to forget", MARK in shell(f"ls /data/data/{keyboard}/files"))
shell("input keyevent HOME")
hook("copy", f"--es text {MARK}")
check("something is copied", until(lambda: hook("clipboard") == MARK, 10), hook("clipboard"))
check("a permission for an app", granted in shell(f"dumpsys package {CHROME}"))
last = state().get("reset_time")
hook("reset")
check("the reset ran", until(lambda: state().get("reset_time") != last and reset_done(), 180), state())
emptied = time.monotonic()
check("the history of the browser is gone", in_browser() == 0, shell(f"grep -rl {SECRET} /data/data/{CHROME}"))
for store in left:
    there, said_ = finds(store)
    check(f"{store}: gone", not there, said_)
check("what the file dialog remembers is gone", MARK not in shell(f"ls /data/data/{documents}/files 2>/dev/null"))
check("what the keyboard remembers is gone", MARK not in shell(f"ls /data/data/{keyboard}/files 2>/dev/null"))
check("the reset has woken the keyboard", "keyboard has not come up" not in shell("logcat -d -s Guppy:*"))
check("and closed it again", not keyboard_shown(), shell("dumpsys input_method | grep -m3 mInputShown"))
check("the same keyboard is chosen", shell("settings get secure default_input_method").split("/")[0].strip() == keyboard)
print(f"      after the reset it takes {keyboard_comes()} s, before {took} s")
check("the keyboard comes", until(keyboard_shown, 5), shell("dumpsys input_method | grep -m3 mInputShown"))
shot("pupil-0-keyboard-after")
languages = hook("keyboard").split()
if len(languages) == 2:
    check("in the language of the tablet", languages[0][:2] == languages[1][:2], languages)
else:
    print(f"note  the language of the keyboard: not measured, this version does not name it ({languages})")
shell("input keyevent HOME")
check("the clipboard is empty", until(lambda: hook("clipboard") == "empty", 20), hook("clipboard"))
check("the permission is gone", granted not in shell(f"dumpsys package {CHROME}"))
check("every step of the reset worked", state().get("reset_failures") == [], state().get("reset_failures"))
check("the wallpaper is the one from before", wallpaper() == before[0], (wallpaper(), before))
check("the volume too", volume() == before[1], (volume(), before))
check("only the Wi-Fi of the school is left", networks() == ["AndroidWifi"], networks())
check("and it is on", until(lambda: "Wifi is enabled" in shell("cmd wifi status"), 10), shell("cmd wifi status")[:300])
check("and connected", until(lambda: "AndroidWifi" in shell("cmd wifi status"), 60), shell("cmd wifi status")[:300])

say("Signs")
teacher = connect()
if not check("the teacher is connected", teacher.state):
    end()

def raises_from_card(sign):
    """On the start screen, whether somebody watches or not."""
    tap("Raise a sign")
    tap(sign)


shell("input keyevent HOME")
check("the card offers a sign, although nobody watches", sees("Raise a sign") and teacher.state.get("picture") in (None, "", "none"), (said(), teacher.state))
shot("pupil-1-card")
raises_from_card("Question")
check("raised from the card: the teacher sees it", teacher.becomes("sign", "question"), teacher.state)
check("the card shows it", sees("Take back: Question"), said())
shot("pupil-1-card-raised")
tap("Take back: Question")
check("a touch takes it back", teacher.becomes("sign", ""), teacher.state)
raises_from_card("Done")
check("another one", teacher.becomes("sign", "done"), teacher.state)
teacher.send(cmd="clear-sign")
check("the teacher takes it away", teacher.becomes("sign", ""), teacher.state)
check("and the card offers it again", sees("Raise a sign"), said())
# Five seconds after an app was emptied, Android 11 ends the process its helpers come from. If Chrome starts one in that
# moment, Android stumbles (ProcessList.createAppZygoteForProcessIfNeeded, NullPointerException) and closes Chrome.
time.sleep(max(0, 8 - (time.monotonic() - emptied)))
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

say("Watched without the accessibility service")


def helped():
    """Is the service there, or the window it draws the note in?"""
    return APP in shell("dumpsys accessibility | grep -A3 -i 'bound services'") or "ty=ACCESSIBILITY_OVERLAY" in shell("dumpsys window windows")


def note_shown():
    return any("ty=APPLICATION_OVERLAY" in block and APP in block for block in shell("dumpsys window windows").split("Window #")[1:])


def watch(when):
    """The teacher looks at the overview, and the pupil can see that."""
    teacher.send(cmd="pictures", on=True)
    check(f"{when}: a picture comes", teacher.becomes("picture", "ok", 40), teacher.state)
    check(f"{when}: the note is there without the service", until(note_shown, 10) and not helped(), shell("dumpsys window windows | grep -E 'Window #|ty='"))


def picture(name):
    """The newest picture, once no other follows."""
    for _ in range(8):
        seen = teacher.pictures
        time.sleep(4)
        if seen == teacher.pictures:
            break
    with open(os.path.join(OUT, f"pupil-{name}.webp"), "wb") as f:
        f.write(teacher.picture)
    return teacher.picture


say("Android's own quick settings")
API = int(shell("getprop ro.build.version.sdk"))
radio = lambda name: shell(f"settings get global {name}_on").strip() != "0"
shell("svc wifi disable")
if API >= 33:  # a rule for device owners forbids it
    time.sleep(3)
    check("the Wi-Fi cannot be switched off", radio("wifi"))
else:
    check("Wi-Fi that was switched off comes back", until(lambda: not radio("wifi"), 10) and until(lambda: radio("wifi"), 20), shell("settings get global wifi_on"))
shell("svc bluetooth enable")
if until(lambda: radio("bluetooth"), 20):
    time.sleep(3)
    shell("svc bluetooth disable")
    check("Bluetooth too", until(lambda: not radio("bluetooth"), 10) and until(lambda: radio("bluetooth"), 20), shell("logcat -d -s Guppy:* | tail -5"))
else:
    print("note  no Bluetooth on this emulator")
tiles = lambda: shell("settings get secure sysui_qs_tiles").strip()
if API < 35:
    check("only the tiles that change nothing for the next one", tiles() == "rotation,dnd,flashlight,dark,night", tiles())
    shell("settings put secure sysui_qs_tiles wifi,bt,rotation")
    check("a pupil's own list does not last", until(lambda: tiles() == "rotation,dnd,flashlight,dark,night", 10), tiles())


def icons():
    """The notifications of Guppy for what is blocked."""
    return sorted(set(re.findall(r"NotificationRecord\([^\n]*?" + APP.replace(".", r"\.") + r"[^\n]*?\bid=(2[0-2])\b", shell("dumpsys notification --noredact"))))


for block in ("localsend", "media", "webfilter"):
    teacher.send(cmd=block, on=True)
until(lambda: teacher.state.get("media") and teacher.state.get("webfilter"), 20)
check("blocks are icons in Android's bar", until(lambda: len(icons()) == 2, 10), icons())
shell("cmd statusbar expand-notifications")
time.sleep(2)
shot("pupil-5-blocks-in-the-shade")
shell("cmd statusbar collapse")
for block in ("localsend", "media", "webfilter"):
    teacher.send(cmd=block, on=False)
check("and go with them", until(lambda: icons() == [], 20), icons())

say("What a pupil has changed is gone after a reset")
LEFT = {"system screen_off_timeout": "1800000", "system font_scale": "1.3", "secure ui_night_mode": "2", "secure accessibility_display_inversion_enabled": "1", "secure high_text_contrast_enabled": "1"}
values = lambda: {name: shell(f"settings get {name}").strip() for name in LEFT}
zen = lambda: shell("settings get global zen_mode").strip()
meant = values()
for name, value in LEFT.items():
    if name != "secure ui_night_mode":
        shell(f"settings put {name} {value}")
shell("cmd uimode night yes; cmd notification set_dnd on")
keyboards = lambda: sorted(shell("ime list -s").split())
voices = keyboards()
if len(voices) > 1:
    shell(f"ime disable {voices[-1]}")
    check("a keyboard or the voice typing is off", keyboards() == voices[:-1], (voices, keyboards()))
else:
    print("note  only one keyboard on this emulator", voices)
time.sleep(3)
changed = values()
check("they are changed", sum(changed[name] != meant[name] for name in LEFT) >= 4 and zen() != "0", (meant, changed, zen()))
last = state().get("reset_time")
hook("reset")
check("the reset ran", until(lambda: state().get("reset_time") != last and reset_done(), 180), state())
time.sleep(3)
# What Android writes for the same thing: a switch that is off, the usual size, the light theme.
SAME = ({"null", "0"}, {"null", "1.0"}, {"null", "1"})
same = lambda name, a, b: a == b or {a, b} <= SAME[1 if name.endswith("font_scale") else 2 if name.endswith("night_mode") else 0]
wrong = {name: (meant[name], now) for name, now in values().items() if not same(name, now, meant[name])}
check("all of it is as before", not wrong, wrong)
check("the keyboards too", keyboards() == voices, (voices, keyboards()))
check("do not disturb has ended", until(lambda: zen() == "0", 10), zen())

if API >= 35:
    say("An app that opens a page of Android's settings")
    opens_again("with the service", 60)

teacher.close()
shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS")  # otherwise Guppy switches the service on again
shell("settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0")
time.sleep(5)
shell("input keyevent HOME")
teacher = connect()
check("the service is off", until(lambda: not helped(), 20), shell("dumpsys accessibility | head -40"))
watch("the start screen")
shell(f"am start -n {CHROME}/com.google.android.apps.chrome.Main")
check("the pupil stays in an app", until(lambda: on_top(CHROME)) and note_shown())
shot("pupil-5a-note-without-service")
in_app = picture("5a-app")
shell(f"pm revoke {ASKING} android.permission.CAMERA; pm clear-permission-flags {ASKING} android.permission.CAMERA user-set user-fixed; am start -n {ASKING}/.Main")
check("Android asks a question", until(lambda: on_top("GrantPermissionsActivity"), 20), shell("dumpsys activity activities | grep -m1 ResumedActivity"))
shot("pupil-5b-question")
paused = picture("5b-paused")
check("and the question stays", on_top("GrantPermissionsActivity"), shell("dumpsys activity activities | grep -m1 ResumedActivity"))
shell("am force-stop com.google.android.permissioncontroller; input keyevent HOME")
until(lambda: on_top("HomeActivity"))
home = picture("5c-home")
check("three different pictures", len({in_app, paused, home}) == 3 and all((in_app, paused, home)), [len(it) for it in (in_app, paused, home)])
shell(f"am force-stop {ASKING}; am start -n {ASKING}/.Main")
until(lambda: on_top("GrantPermissionsActivity"), 20)
check("while Android hides the note there is the same sentence every time", picture("5d-paused") == paused, len(teacher.picture))
shell("am force-stop com.google.android.permissioncontroller; input keyevent HOME")
before = teacher.pictures
shell(f"am stopservice {APP}/.capture.CaptureService")  # what "Stop sharing" of newer versions does
check("a recording that was stopped starts again", until(lambda: teacher.pictures > before + 1 and "CaptureService" in shell(f"dumpsys activity services {APP}"), 30), teacher.pictures - before)
again = picture("5e-again")
check("and shows the tablet", again not in (paused, b""), len(again))



def in_settings():
    return bool(re.search(r"com\.android\.settings/(?!.*ActionDisabledByAdmin)|DefaultApp|[Ss]afety[Cc]enter", next((it for it in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in it), "")))


def led_away(name, open_page, times=20):
    """How long a page of the settings can be in front. Counted is every one that is still there after two seconds."""
    stayed, came = 0, 0
    for _ in range(times):
        shell("logcat -b events -c")
        open_page()
        time.sleep(2)
        stayed += in_settings()
        came += bool(re.search(r"wm_(set_resumed|on_resume_called|resume)[^\n]*(settings|DefaultApp|[Ss]afety)", shell("logcat -b events -d")))
        shell("cmd statusbar collapse; input keyevent HOME")
        time.sleep(.5)
    check(f"{name}: gone every time", came and not stayed, f"{came} of {times} came, {stayed} stayed")


if API >= 35:
    say("Android's settings without the accessibility service")
    for name, action in (("the settings", "android.settings.SETTINGS"), ("the page of an app", f"android.settings.APPLICATION_DETAILS_SETTINGS -d package:{ASKING}"), ("the theme", "android.settings.DARK_THEME_SETTINGS"),
                         ("the start screen", "android.settings.HOME_SETTINGS"), ("the default apps", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS"), ("privacy", "android.settings.PRIVACY_SETTINGS")):
        led_away(name, lambda action=action: shell(f"am start -a {action}"))
    shell("cmd statusbar expand-settings")
    time.sleep(3)
    spots = {it: find(it) for it in ("Internet", "Bluetooth", "Airplane mode", "Auto-rotate screen")}
    shell("cmd statusbar collapse")
    for name, spot in spots.items():
        if check(f"a tile: {name}", spot, "not found"):
            led_away(f"{name}, held", lambda spot=spot: shell(f"cmd statusbar expand-settings; sleep 1.2; input swipe {spot.x} {spot.y} {spot.x} {spot.y} 900"), 8)
    # The buttons are only there below a notification, and every version calls them something else.
    shell("cmd notification post -t E2E e2e Words")
    leads = re.compile(r"(?i)^manage|^history$|notification (settings|history)")
    # Right after the tiles Android 16 once showed the notifications without the button, with room enough for it.
    for attempt in range(1, 4):
        shell("cmd statusbar expand-notifications")
        time.sleep(3)
        manage = next((it for it in nodes() if any(leads.search(word) for word in it.words)), None)
        there = said()
        shot("pupil-5d-shade")
        shell("cmd statusbar collapse")
        if manage:
            break
        print(f"note  the shade came without the button (attempt {attempt})", flush=True)
        time.sleep(2)
    if check("\"Manage\" in the shade", manage, there):
        print("note  it is called", manage.words)
        led_away("Manage", lambda: shell(f"cmd statusbar expand-notifications; sleep 1.2; input tap {manage.x} {manage.y}"), 8)
    opens_again("without the service", 5)
    hook("admin")
    shell("am start -a android.settings.SETTINGS")
    time.sleep(5)
    check("for an admin they stay open", in_settings(), shell("dumpsys activity activities | grep -m1 ResumedActivity"))
    shell("input keyevent HOME")
    time.sleep(3)
    led_away("afterwards", lambda: shell("am start -a android.settings.SETTINGS"), 5)
    shell("input keyevent SLEEP; sleep 20; input keyevent WAKEUP; wm dismiss-keyguard")
    led_away("after a sleep", lambda: shell("am start -a android.settings.SETTINGS"), 5)

say("Restart from the classroom")
boot = boot_count()
teacher.send(cmd="power", action="reboot")
if check("the tablet restarts", until(lambda: "device" not in adb("devices").split("\n", 1)[-1], 60), adb("devices")):
    adb("wait-for-device")
    check("and is there again", until(lambda: boot_count() == boot + 1, 240), boot_count())
    reconnect(boot + 1)
    check("after a reset", until(reset_done, 240), state())
    teacher.close()
    teacher = connect()
    watch("after the restart")
    if API >= 35:
        led_away("after the restart", lambda: shell("am start -a android.settings.SETTINGS"), 5)
    shot("pupil-5f-after-restart")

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
check("its only app opens by itself after a restart", until(lambda: on_top(CHROME), 180), state())
check("and after a restart", held(), state())
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])
end()
