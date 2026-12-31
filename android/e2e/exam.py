#!/usr/bin/env python3
"""An exam: a kiosk with one app has no way to files, whatever that app asks Android for.

    GUPPY_APK      the test build
    ANDROID_HOME   the Android SDK, for the app of the exam
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator. Network drives are set up, but no server is needed.
"""
import glob
import os
import re
import subprocess
import tempfile
import time

from tablet import APP, adb, boot_count, check, end, find, hook, on_top, reconnect, reset_done, said, say, sees, set_up, shell, shot, standard_without, state, tap, until

EXAM = "org.example.exam"
folder = tempfile.mkdtemp()

CLOCKS = ("com.google.android.deskclock", "com.android.deskclock")
CALENDARS = ("com.google.android.calendar", "com.android.calendar")

# Asks for files in every way an app can. Everything it starts belongs to its own window, as with a real app.
SOURCE = """package org.example.exam;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
public class Main extends Activity {
    public void onCreate(Bundle state) {
        super.onCreate(state);
        ask(getIntent());
    }
    protected void onNewIntent(Intent intent) { ask(intent); }
    private void ask(Intent asked) {
        String how = asked.getStringExtra("how");
        if (how == null) return;
        Intent wanted;
        switch (how) {
            case "open": wanted = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"); break;
            case "create": wanted = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain"); break;
            case "tree": wanted = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE); break;
            case "content": wanted = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"); break;
            case "image": wanted = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"); break;
            case "pick": wanted = new Intent("android.provider.action.PICK_IMAGES"); break;
            case "gallery": wanted = new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI); break;
            case "photo": wanted = new Intent("android.media.action.IMAGE_CAPTURE"); break;
            case "browse": wanted = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .setPackage(asked.getStringExtra("from")); break;
            case "pdf": wanted = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://org.example.exam/sheet.pdf"), "application/pdf"); break;
            case "calculator": wanted = new Intent(Intent.ACTION_MAIN).setClassName("org.fossify.math", "org.example.exam.Main"); break;
            case "drive": wanted = new Intent(Intent.ACTION_VIEW).setDataAndType(
                Uri.parse("content://com.android.externalstorage.documents/root/primary"), "vnd.android.document/root"); break;
            default: wanted = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "exam"); break;
        }
        try {
            startActivityForResult(wanted, 1);
        } catch (RuntimeException refused) {
            android.util.Log.i("Exam", how + " refused: " + refused);
        }
    }
}
"""


def newest(pattern):
    def number(path):
        return [int(n) for n in "".join(c if c.isdigit() else " " for c in path.split("/")[-2]).split()] or [0]
    return max(glob.glob(os.environ["ANDROID_HOME"] + pattern), key=number)


def app(package=EXAM, label="Exam", rights="", opens=""):
    """The app of the exam, or one that only bears the name of a standard app: the test needs no internet for it."""
    manifest, source, bare, apk, store = (f"{folder}/{name}" for name in ("AndroidManifest.xml", "Main.java", "bare.apk", f"{package}.apk", "debug.p12"))
    platform, tools = newest("/platforms/*/android.jar"), os.path.dirname(newest("/build-tools/*/aapt2"))
    with open(source, "w", encoding="utf-8") as f:
        f.write(SOURCE)
    with open(manifest, "w", encoding="utf-8") as f:
        f.write(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}">{rights}
            <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34" />
            <application android:label="{label}"><activity android:name="org.example.exam.Main" android:exported="true" android:launchMode="singleTop">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>{opens}
            </activity></application></manifest>""")
    run = lambda *command: subprocess.run(command, check=True, cwd=folder, stderr=subprocess.DEVNULL)  # noqa: E731
    run("javac", "--release", "11", "-cp", platform, "-d", f"{folder}/classes", source)
    run(f"{tools}/d8", "--min-api", "30", "--lib", platform, "--output", folder, *glob.glob(f"{folder}/classes/org/example/exam/*.class"))
    run(f"{tools}/aapt2", "link", "-o", bare, "--manifest", manifest, "-I", platform)
    run("zip", "-q", "-j", bare, f"{folder}/classes.dex")
    run(f"{tools}/zipalign", "-f", "4", bare, apk)
    if not os.path.exists(store):
        run("keytool", "-genkeypair", "-keystore", store, "-storepass", "e2e-test", "-alias", "e2e", "-keyalg", "RSA", "-dname", "CN=e2e")
    run(f"{tools}/apksigner", "sign", "--ks", store, "--ks-pass", "pass:e2e-test", apk)
    return apk


def basics():
    """Stand-ins for four of the standard apps, installed before Guppy looks for the real ones."""
    pdf = """<intent-filter><action android:name="android.intent.action.VIEW" /><category android:name="android.intent.category.DEFAULT" />
        <data android:scheme="content" android:mimeType="application/pdf" /></intent-filter>"""
    right = '<uses-permission android:name="android.permission.READ_CALENDAR" /><uses-permission android:name="android.permission.READ_CONTACTS" />'
    return [app("org.fossify.documents", "Basic documents", opens=pdf), app("org.fossify.math", "Basic calculator"),
            app("org.fossify.clock", "Basic clock"), app("org.fossify.calendar", "Basic calendar", rights=right)]


def present(names):
    """Those of [names] that Android shows; hidden ones are missing."""
    return [it for it in names if it in re.findall(r"^package:(\S+)$", shell("pm list packages"), re.M)]


def front():
    return shell("dumpsys activity activities | grep ResumedActivity | head -1").strip()


def ask(how, more=""):
    """Afresh: a dialog that is still open would answer for the next one, also one of Android itself in the same window."""
    shell(f"am force-stop {EXAM}")
    shell(f"am start --activity-clear-task -n {EXAM}/.Main --es how {how} {more}")


def files_open(seconds=6):
    return until(lambda: on_top("documentsui"), seconds)


stayed = []  # what elsewhere() has seen last


def elsewhere(seconds=8, allowed=()):
    """Something else than the app of the exam, Guppy and the note of Android that refuses it, and it stays. The choice
    of pictures up to Android 14 can only be closed again."""
    since, end_of_wait = None, time.monotonic() + seconds
    stayed.clear()
    while since or time.monotonic() < end_of_wait:
        asked = time.monotonic()
        now = front()
        if since and time.monotonic() - asked > 2:
            since = time.monotonic()  # the whole emulator stood still, seen for 4 s: that is no staying
        if not now or any(it in now for it in (f" {EXAM}/", f"{APP}/", " android/", *allowed)):
            since = None
        elif since and time.monotonic() - since > 3:
            stayed.append(now)
            return True
        else:
            since = since or time.monotonic()
        time.sleep(0.3)
    return False


def closings():
    """How often Guppy has closed the choice of files of another app."""
    return shell("logcat -d -s Guppy:I").count("closed the choice of pictures")


def closing_ended():
    """On a slow emulator the page that was closed can report itself once more, seconds later. Guppy then closes what is open
    by that time, so nothing new is opened before."""
    shell("input keyevent HOME")
    counts = []
    return until(lambda: counts.append(closings()) or time.sleep(1) or len(counts) > 3 and len(set(counts[-4:])) == 1, 30)


def file_app():
    name = re.search(r"^package:(\S*documentsui)$", shell("pm list packages documentsui"), re.M)
    return name.group(1) if name else ""


def stopped():
    """Whether Android itself holds its file app."""
    name = re.search(r"^package:(\S*documentsui)$", shell("pm list packages documentsui"), re.M)
    return bool(name) and " suspended=true" in shell(f"dumpsys package {name.group(1)}")


def kiosk(*packages):
    hook("kiosk", f"--es package {','.join(packages)}")
    until(lambda: state().get("lock_task") == 1, 20)
    time.sleep(1)


say("Before the setup")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
installed = [adb("install", "-r", apk) for apk in (app(), *basics())]
check("the app of the exam and stand-ins for the standard apps", all("Success" in it for it in installed), installed)
twins = present(CLOCKS + CALENDARS)
check("this Android has a clock or a calendar of its own", twins)
set_up({
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
    "android.json": {"remove": standard_without("documents", "calculator", "clock", "calendar")},
    "netdrives.json": {"services": [{"name": "Schule", "drives": [{"name": "Eigene Dateien", "url": "dav://10.0.2.2:8765/"}]}]},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())

# The sign-in is offered until somebody touches it. Else it comes over an app that this test opens without a touch.


def touched():
    shell("input tap 20 400")
    time.sleep(1)
    return state().get("new_session") is False


check("a touch ends the offer to sign in", until(touched, 60), state())

say("Without a kiosk, so that the test can see the difference")
shell("input keyevent HOME")
check('"Meine Dateien" is there', sees("My files", "Meine Dateien"), said())
ask("open")
check("the app opens Android's file dialog", files_open(20), front())
check("nothing is stopped", not stopped())
check("the clock and the calendar of the tablet are still there", present(twins) == twins, present(twins))
for name in twins:
    shell(f"mkdir -p /data/data/{name}/files; echo x > /data/data/{name}/files/left-by-a-pupil")
rights = shell("dumpsys package org.fossify.calendar")
check("the calendar may read dates", "READ_CALENDAR: granted=true" in rights and "READ_CONTACTS: granted=false" in rights, re.findall(r".*granted=.*", rights))
ask("pdf")
check("a PDF opens in the standard app without a question", until(lambda: "org.fossify.documents" in front(), 15), front())
ask("open")
check("the file dialog once more", files_open(20), front())
# It stays open.

say("An exam with one app")
kiosk(EXAM)
check("the kiosk is on", state().get("lock_task") == 1, state())
check("a file dialog from before is gone", not files_open(), front())
check("the file app is stopped, without a gap", stopped() and state().get("files_gap") is False, state())
# Also where it does not answer yet: Android switches its pages on some time after a start. Before Android 15 there is none,
# there the service closes the one of the storage for media, see "pick" below.
for name in re.findall(r"^package:(\S*\.photopicker)$", shell("pm list packages -s photopicker"), re.M):
    held = re.findall(r"User 0:.*", shell(f"dumpsys package {name}"))
    check(f"and Android's choice of pictures, {name}", any("suspended=true" in it for it in held), held)
shot("exam-before")
shell("input keyevent HOME")
time.sleep(1)
check('no "Meine Dateien"', not find("My files", "Meine Dateien"), said())
shot("exam-start")
for how in ("open", "create", "tree", "content", "image", "pick", "gallery", "drive", "pdf", "calculator"):
    ask(how)
    check(f"no files when the app asks to {how}", not elsewhere(), (stayed, front(), shell("logcat -d -v time -s Guppy:* | tail -5")))
    shot(f"exam-{how}")
    shell("input keyevent HOME")
    time.sleep(1)
ask("share")
if sees("My files", "Save in My files", "In Meine Dateien speichern", "Guppy", seconds=6):
    tap(next(it for it in ("Guppy", "Save in My files", "In Meine Dateien speichern", "My files") if find(it)))
time.sleep(3)
check("nor by sharing", not on_top("SaveActivity") and not on_top("FilesActivity") and not on_top("documentsui"), front())
shot("exam-share")
shell("input keyevent HOME")
shell("am start -a android.intent.action.VIEW -t vnd.android.document/root -d content://com.android.externalstorage.documents/root/primary")
check("nor by the file app itself", not files_open(), front())
shell(f"am start -n {APP}/.FilesActivity")
time.sleep(3)
check("nor by the page of Guppy", not on_top("FilesActivity"), front())

say("An exam with one app and the camera")
camera = re.search(r"^([\w.]+)/", shell("cmd package resolve-activity --brief -a android.media.action.IMAGE_CAPTURE | tail -1"), re.M)
if check("this Android has a camera app", camera):
    kiosk(EXAM, camera.group(1))
    ask("photo")
    check("the app can take a picture", until(lambda: camera.group(1) in front(), 15), front())
    time.sleep(5)
    check("and the camera stays", camera.group(1) in front(), front())
    shot("exam-camera")
    ask("image")
    check("but still no pictures from the tablet", not elsewhere(), front())

say('A kiosk that names "Meine Dateien"')
kiosk(EXAM, APP)
time.sleep(3)
check("the start screen offers both, and none opens by itself", APP in front(), front())
shell("input keyevent HOME")
check("it is there", sees("My files", "Meine Dateien"), said())
shell(f"am start -n {APP}/.FilesActivity")
tablet_files = [it for it in ("Files on this tablet", "Dateien auf diesem Tablet") if sees(it, seconds=10)]
if check("with the files of the tablet", tablet_files, said()):
    tap(tablet_files[0])
    check("in Android's file app", files_open(20), front())
    shot("exam-with-files")
ask("open")
check("and the app of the exam opens files as always", files_open(20), front())
time.sleep(5)
check("nobody closes them", files_open(1), front())
shell("input keyevent HOME")
ask("gallery")
check("but not those of an app that is not on the list", not elsewhere(), front())
closing_ended()
ask("browse", f"--es from {file_app()}")
if check("the dialog that also names other apps", files_open(20), front()):
    time.sleep(2)
    shot("exam-other-apps")
    others = [it for it in ("Photos", "Fotos", "Drive", "Google Drive") if find(it)]
    if check("it offers one", others, said()):
        before = closings()
        tap(others[0])
        check(f"{others[0]} is closed at once", until(lambda: closings() > before, 10), front())
        check("and leads back", not elsewhere(allowed=("documentsui",)), front())
shell("input keyevent HOME")
hook("kiosk_end")
time.sleep(3)
check("afterwards nothing is stopped", until(lambda: not stopped(), 10))
ask("open")
check("and the file dialog is back", files_open(20), front())

say("A restart in the middle of an exam")
kiosk(EXAM)
check("the file app is stopped", until(stopped, 10), state())
boot = boot_count()
subprocess.run(["adb", "reboot"], check=False, timeout=60)
time.sleep(15)
adb("wait-for-device")
until(lambda: boot_count() > boot, 240)
reconnect(boot + 1)
check("the reset ran", until(reset_done, 240), state())
check("the exam is over", state().get("lock_task") == 0, state())
check("the file app is not stopped any more", until(lambda: not stopped(), 20))
ask("open")
check("the file dialog is back", files_open(20), front())
check("the clock and the calendar of the tablet are emptied too", not [it for it in twins if "left-by-a-pupil" in shell(f"ls /data/data/{it}/files 2>/dev/null")])
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-600:])
end()
