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

from tablet import APP, adb, boot_count, check, end, find, hook, on_top, reconnect, reset_done, said, say, sees, set_up, shell, shot, state, tap, until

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
        now = front()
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
    "admin.json": {"password": "e2e-password"},
    "android.json": {"remove": ["browser", "gallery", "music", "camera", "notes", "localsend"]},
    "netdrives.json": {"services": [{"name": "Schule", "drives": [{"name": "Eigene Dateien", "url": "dav://10.0.2.2:8765/"}]}]},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())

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

time.sleep(45)
print("LOG", shell("logcat -d -v time -s Guppy:I | grep -E 'one more reset|in use|reset|update'"), flush=True)
end()
