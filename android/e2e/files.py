#!/usr/bin/env python3
"""A WebDAV server and the checks of "Meine Dateien" for the emulator test.

    files.py      (called by run.sh; netdrives.json must name dav://10.0.2.2:8765/)

Prints "ok" and "FAIL" lines as run.sh does. Only the standard library is needed.
"""
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.parse

import dav
import tablet
from dav import PASSWORD, ROOT, USER

APP = "io.github.wi_wissen.goldfish"
root = "0:"


def check(name, good, detail=""):
    print(f"ok    {name}" if good else f"FAIL  {name}\n      {str(detail)[:500]}", flush=True)
    return good


def shell(command):
    done = subprocess.run(["adb", "shell", command], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=90)
    return done.stdout.decode(errors="replace").replace("\r", "")


def hook(command, extras=""):
    text = shell(f"am broadcast -n {APP}/.E2eReceiver --es do {command} {extras}")
    return text[text.index('data="') + 6:text.rindex('"')] if 'data="' in text else text


def until(condition, seconds=20):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if condition():
            return True
        time.sleep(0.5)
    return False


WRITER = "org.example.writer"
WRITER_SOURCE = """package org.example.writer;
import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import java.io.InputStream;
import java.io.OutputStream;
public class Main extends Activity {
    public void onCreate(Bundle state) {
        super.onCreate(state);
        // All on the main thread, as many small apps do it.
        if ("r".equals(getIntent().getStringExtra("mode"))) {
            try (InputStream file = getContentResolver().openInputStream(getIntent().getData())) {
                byte[] text = new byte[200];
                Log.i("Writer", "read " + new String(text, 0, Math.max(file.read(text), 0), "UTF-8").trim());
            } catch (Exception refused) {
                Log.i("Writer", "refused: " + refused);
            }
            finish();
            return;
        }
        try (OutputStream file = getContentResolver().openOutputStream(getIntent().getData(), getIntent().getStringExtra("mode"))) {
            file.write((getIntent().getStringExtra("text") + "\\n").getBytes("UTF-8"));
            Log.i("Writer", "saved");
        } catch (Exception refused) {
            Log.i("Writer", "refused: " + refused);
        }
        finish();
    }
}
"""


def write(path, text):
    """With Android's own command, which comes without the name of an app."""
    answer = shell(f"echo '{text}' | content write --uri '{document(path)}'").strip()
    if answer:
        print(f"note  content write: {answer[:600]}", flush=True)


def app_writes(path, text, mode="wt"):
    """An app as any other saves a file somebody has chosen in the file dialog. What it says about it."""
    count = "logcat -d -v raw -s Writer:I | grep -cE '^(saved|read|refused)'"  # "logcat -c" does not always empty it
    before = int(shell(count) or 0)
    granted = hook("grant", f"--es package {WRITER} --es uri '{document(path)}'")
    shell(f"am start -n {WRITER}/.Main -d '{document(path)}' --es mode {mode} --es text '{text}'")
    if not until(lambda: int(shell(count) or 0) > before):
        return f"nothing, {granted}"
    return shell("logcat -d -v raw -s Writer:I | grep -E '^(saved|read|refused)' | tail -1").strip()


def document(path):
    # The id of the drive changes with every sign-in.
    return f"content://{APP}.files/document/" + urllib.parse.quote(root + path, safe="")


ROADS = f"content query --uri content://{APP}.files/root"
big = bytes(range(256)) * 12_000                  # 3 MB, read in pieces
(ROOT / "Aufsatz.txt").write_text("vom Laptop\n")
(ROOT / "Physik").mkdir()
(ROOT / "Physik" / "Bild.bin").write_bytes(big)
(ROOT / "Physik" / "Notiz.txt").write_text("etwas Laengeres von vorher, das ganz weichen muss\n")
(ROOT / ".goldfish.json").write_text('{"style": "dark", "wallpaper": "beach"}')
dav.start()

check("nobody is signed in, no drive is shown", "No result" in shell(ROADS), shell(ROADS))
answer = hook("sign_in", f"--es user {USER} --es password wrong")
check("a wrong password is refused", answer == "drive_sign_in", answer)
answer = hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
if check("sign-in", answer == "ok", answer):
    roots = shell(ROADS)
    root = (re.search(r"document_id=([^,\s]*)", roots) or [None, "0:"])[1]
    check("the drive is in the file dialog", "title=E2E" in roots, roots)
    listing = shell(f"content query --uri {document('')}/children")
    check("with its files, without hidden ones", "Aufsatz.txt" in listing and "Physik" in listing and ".goldfish" not in listing, listing)
    text = shell(f"content read --uri '{document('Aufsatz.txt')}'")
    check("the file from the laptop opens", text == "vom Laptop\n", text)
    summed = shell(f"content read --uri '{document('Physik/Bild.bin')}' | sha256sum")
    check("a large file arrives complete", hashlib.sha256(big).hexdigest() in summed, summed)
    folder = tempfile.mkdtemp()
    with open(folder + "/Main.java", "w", encoding="utf-8") as file:
        file.write(WRITER_SOURCE)
    apk = tablet.build_app(folder, WRITER, '<application android:label="Writer"><activity android:name=".Main" android:exported="true" /></application>', folder)
    tablet.adb("push", apk, "/sdcard/Download/writer.apk")
    answer = hook("install", "--es file /sdcard/Download/writer.apk")  # everybody else may not
    check("the app that saves is there", until(lambda: f"package:{WRITER}" in shell("pm list packages").split(), 60), answer)
    def nameless():     # also those of a run before on the same tablet
        return shell("logcat -d -s Guppy:W").count("a caller without a name")
    for mode in ("wt", "rwt"):
        before = nameless()
        said = app_writes("Physik/Notiz.txt", f"von einer App, {mode}", mode)
        check(f"an app saves into the drive ({mode})", said == "saved" and until(lambda: (ROOT / "Physik/Notiz.txt").read_text() == f"von einer App, {mode}\n"),
              (said, hook("unsaved"), (ROOT / "Physik/Notiz.txt").read_text()))
        named = said == "saved" and nameless() == before
        check("and Android names it, unlike the command of the shell below", named)
    said = app_writes("Physik/Notiz.txt", "", "r")
    check("and opens it again", said == "read von einer App, rwt", said)
    shell("rm /sdcard/Download/writer.apk; input keyevent HOME")
    write("Aufsatz.txt", "vom Tablet")
    check("the change is on the drive", until(lambda: (ROOT / "Aufsatz.txt").read_text() == "vom Tablet\n"), (ROOT / "Aufsatz.txt").read_text())
    check("appearance of the person", hook("look") == "DARK beach", hook("look"))
    until(lambda: "beach" in hook("theme"))
    before = hook("theme")
    check("the picture of the person is behind the apps too", "beach" in before, "beach" in before or before + "\n" + hook("look_state"))
    # Chosen on the tablet: a picture that Goldfish OS does not know.
    # On the page itself, as people do: Android takes over the colours at once only from the app in front.
    hook("settings")
    in_front = r"dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity'"
    check("the page of the settings is open", until(lambda: "SettingsActivity" in shell(in_front)), shell(in_front))
    hook("choose_picture", "--es id lilies")
    look = ROOT / ".guppy.json"
    check("other apps are dark with the person", until(lambda: "yes" in shell("cmd uimode night")), shell("cmd uimode night"))
    check("a choice is stored on the drive", until(lambda: look.exists() and '"lilies"' in look.read_text()), sorted(p.name for p in ROOT.iterdir()))
    check("and not in the file of Goldfish OS", "lilies" not in (ROOT / ".goldfish.json").read_text(), (ROOT / ".goldfish.json").read_text())
    check("Android has the new picture", until(lambda: "lilies" in hook("theme")), hook("theme"))
    if int(shell("getprop ro.build.version.sdk")) >= 31:
        # Android's ThemeOverlayController takes the colours at once if it has heard before that they come from the app
        # in front. The two messages race, and otherwise it keeps the colours until the screen goes off.
        # The picture is a photo, but the colour is the one that was chosen.
        hook("choose_color", "--es color e62d42")

        def followed():
            red, green, blue = bytes.fromhex(hook("theme").split()[-1])[1:]
            return red > green + 40 and red > blue + 40

        at_once = until(followed)
        if not at_once:
            shell("input keyevent SLEEP")
            time.sleep(5)
            shell("input keyevent WAKEUP")
        check("other apps get the chosen colour, not that of the picture, at the latest when the screen was off", at_once or until(followed),
              before + " -> " + hook("theme") + "\n" + shell("logcat -d -v time -s ThemeOverlayController:V | grep -E 'olor events|colors received|seed color' | cut -c1-130 | tail -8"))
        print("note  other apps got the colours " + ("at once" if at_once else "not before the screen was off, or not at all"), flush=True)
    # The drive in Android's own file app.
    def my_files():
        shell(f"am start -n {APP}/.FilesActivity")
        return tablet.sees("E2E")

    shell("input keyevent HOME")
    check("one sign for files on the start screen", tablet.sees("Meine Dateien", "My files") and not tablet.find("Files", "Dateien"), tablet.said())
    my_files()
    tablet.tap("E2E")
    check("a drive opens in Android's file app", until(lambda: tablet.on_top("documentsui")), shell("dumpsys activity activities | grep ResumedActivity"))
    check("with the files of the person", tablet.sees("Aufsatz.txt") and tablet.find("Physik"), tablet.said())
    tablet.shot("06-files-android")
    tablet.sees("Search", "Suchen", "Suche")  # the bar at the top can come after the files
    search = next((it for it in ("Search", "Suchen", "Suche") if tablet.find(it)), None)
    if check("and a search", search, tablet.said()):
        tablet.tap(search)
        shell("input text bild; input keyevent ENTER")
        check("which finds a file in a folder", tablet.sees("Bild.bin", seconds=30) and not tablet.find("Aufsatz.txt"), tablet.said())
        tablet.shot("06-files-search")
    # Android tells an app in the background later about the new sign-in, and the file app keeps its old list until then.
    shell("input keyevent HOME")
    time.sleep(6)
    check("signed in again", hook("sign_in", f"--es user {USER} --es password {PASSWORD}") == "ok")
    root = (re.search(r"document_id=([^,\s]*)", shell(ROADS)) or [None, "0:"])[1]
    my_files()
    tablet.tap("E2E")
    check("the file app shows the files of the new sign-in at once", tablet.sees("Aufsatz.txt"), tablet.said())
    hook("kiosk", f"--es package com.android.chrome,{APP}")
    time.sleep(3)
    my_files()
    tablet.tap("E2E")
    check("in a kiosk that names it too", until(lambda: tablet.on_top("documentsui")) and tablet.sees("Aufsatz.txt"), tablet.said())
    hook("kiosk_end")
    time.sleep(3)
    shell("input keyevent HOME")
    # As a person does it, with an app in between that keeps something.
    VIEWER = "com.android.chrome"

    def leave_traces():
        shell(f"mkdir -p /data/data/{VIEWER}/files; echo x > /data/data/{VIEWER}/files/of-mia; echo x > /sdcard/Download/of-mia.txt")
        shell(f"monkey -p {VIEWER} -c android.intent.category.LAUNCHER 1")
        there = until(lambda: tablet.on_top(VIEWER), 20)
        time.sleep(6)  # emptied, it opens a second page of its own a moment later, in front of whatever is there then
        return there and "yes" in shell(f"test -e /data/data/{VIEWER}/files/of-mia && echo yes")

    def is_clean():
        return "yes" not in shell(f"test -e /data/data/{VIEWER}/files/of-mia -o -e /sdcard/Download/of-mia.txt && echo yes")

    def ask_to_leave():
        """Up to the one question."""
        shell(f"am start -n {APP}/.FilesActivity")
        tablet.tap("Sign out" if tablet.sees("Sign out", seconds=20) else "Abmelden")
        return tablet.sees("Sign out?", "Abmelden?", seconds=10)

    def fresh():
        """The new session has begun and somebody has seen the sign-in."""
        done = until(tablet.reset_done, 150) and until(lambda: tablet.on_top("FilesActivity"), 40)
        time.sleep(5)
        shell("input keyevent HOME")
        return done

    check("an app keeps something", leave_traces())
    check("the page asks once", ask_to_leave(), tablet.said())
    tablet.shot("06-sign-out")
    before = tablet.state().get("reset_time")
    button = "Sign out" if tablet.find("Sign out") else "Abmelden"
    tablet.tap(button)
    check("then the reset begins at once", until(lambda: tablet.state().get("resetting") or tablet.state().get("reset_time") != before, 10), tablet.state())
    check("nobody is asked again", not tablet.find("Do not reset", "Nicht zurücksetzen"), tablet.said())
    check("and nothing is left of the person", fresh() and is_clean(), tablet.state())
    check("and light again without", until(lambda: "no" in shell("cmd uimode night")), shell("cmd uimode night"))
    check("no car mode is left", "no" in shell("cmd uimode car"), shell("cmd uimode car"))
    check("the picture goes with the person", until(lambda: "lilies" not in hook("theme")), hook("theme"))
    check("the drive is gone", "No result" in shell(ROADS), shell(ROADS))
    text = shell(f"content read --uri '{document('Aufsatz.txt')}'")
    check("and its files are closed", "vom Tablet" not in text, text)
    answer = hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
    text = shell(f"content read --uri '{document('Aufsatz.txt')}'")
    check("the old address stays closed after the next sign-in", answer == "ok" and "vom Tablet" not in text, answer + text)
    old = shell(f"pidof {APP}").split()[:1]
    check("an app keeps something again", leave_traces() and ask_to_leave(),
          shell("logcat -d -v time -s ActivityTaskManager:I Guppy:V | grep -E 'START u0|Displayed|Guppy' | tail -20"))
    tablet.tap(button)
    until(lambda: tablet.state().get("resetting"), 10)
    shell(f"kill -9 {' '.join(old)}")
    time.sleep(15)  # the app closes USB debugging when it starts
    if not until(lambda: tablet.state().get("finished"), 40):
        tablet.adb("kill-server")
        until(lambda: tablet.state().get("finished"), 60)
    tablet.root()
    if "GUPPY_AFTER_START" in os.environ:
        hook(os.environ["GUPPY_AFTER_START"])  # what two_networks.py has set is lost with the app
    check("the app dies in the middle, and the tablet is emptied all the same", fresh() and is_clean(), tablet.state())
    answer = hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
    check("the next one signs in", answer == "ok", answer)
    # A drive that is away, slow and back again.
    essay = ROOT / "Aufsatz.txt"
    root = (re.search(r"document_id=([^,\s]*)", shell(ROADS)) or [None, "0:"])[1]

    def says(*words):
        return tablet.sees(*words, seconds=30)

    def unsaved(wanted, seconds=40):
        return until(lambda: hook("unsaved") == wanted, seconds)

    shell("input keyevent HOME")
    dav.away = True
    write("Aufsatz.txt", "im Funkloch")
    check("a file the drive did not take is known", unsaved("0 [Aufsatz.txt] UNREACHABLE lost=false"), hook("unsaved"))
    text = shell(f"content read --uri '{document('Aufsatz.txt')}'")
    check("and is not lost", text == "im Funkloch\n" and essay.read_text() == "vom Tablet\n", text)
    check("the start screen names it", says("Try again", "Erneut versuchen") and says("Aufsatz.txt"), tablet.said())
    tablet.shot("06-files-not-saved")
    answer = hook("sign_out")
    check("no sign-out that loses it", answer == "busy", answer)
    dav.away, dav.slow = False, 20  # so slow that the tablet, which tries again by itself, is not faster than the tap
    again = "Try again" if tablet.find("Try again") else "Erneut versuchen"
    tablet.tap(again)
    check("sent again to a slow drive", unsaved("1 [] null lost=false", 5), hook("unsaved"))
    check("and stored", unsaved("0 [] null lost=false") and essay.read_text() == "im Funkloch\n", essay.read_text())
    dav.slow, dav.away = 0, True
    write("Aufsatz.txt", "diesmal von selbst")  # longer than the text before: "content write" does not shorten a file
    check("away once more", unsaved("0 [Aufsatz.txt] UNREACHABLE lost=false"), hook("unsaved"))
    time.sleep(20)  # several tries
    check("the sign stays while the tablet tries again", hook("unsaved") == "0 [Aufsatz.txt] UNREACHABLE lost=false", hook("unsaved"))
    # An exam without files stops Android's file app and clears what it keeps. The waiting file is not there.
    hook("kiosk", "--es package com.android.chrome")
    time.sleep(8)
    check("nor does an exam lose it", hook("unsaved") == "0 [Aufsatz.txt] UNREACHABLE lost=false", hook("unsaved"))
    hook("kiosk_end")
    time.sleep(3)
    dav.away = False
    check("stored without a touch", unsaved("0 [] null lost=false", 75) and essay.read_text() == "diesmal von selbst\n", essay.read_text())
    dav.slow = 6
    check("the sign is gone", until(lambda: tablet.find("Meine Dateien", "My files") and not tablet.find(again), 20), tablet.said())

    def reset():
        """Seconds until the tablet is ready, and whether nobody saw anything but the cover meanwhile."""
        start = time.monotonic()
        hook("reset")
        time.sleep(1.5)
        covered = tablet.on_top("HomeActivity")
        until(tablet.reset_done, 120)
        return time.monotonic() - start, covered

    write("Aufsatz.txt", "kurz vor dem Reset")
    took, covered = reset()
    check("a reset waits for a slow drive", essay.read_text() == "kurz vor dem Reset\n" and hook("unsaved") == "0 [] null lost=false",
          f"{took:.0f} s {essay.read_text()} {hook('unsaved')}")
    check("behind the cover", covered)
    dav.slow = 0
    answer = hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
    root = (re.search(r"document_id=([^,\s]*)", shell(ROADS)) or [None, "0:"])[1]
    dav.slow = 90
    write("Aufsatz.txt", "zu lange")
    took, covered = reset()
    check("but not for ever", answer == "ok" and 30 <= took < 75, f"{answer} {took:.0f} s")
    check("the next one is told, without a name", hook("unsaved") == "0 [] null lost=true", hook("unsaved"))
    check("the sign-in is offered", until(lambda: tablet.on_top("FilesActivity"), 30))
    time.sleep(5)  # the page counts as seen
    shell("input keyevent HOME")
    check("on the start screen", says("Got it", "Verstanden") and not tablet.find("Aufsatz.txt"), tablet.said())
    tablet.shot("06-files-lost")
    tablet.tap("Got it" if tablet.find("Got it") else "Verstanden")
    check("until it was read", hook("unsaved") == "0 [] null lost=false", hook("unsaved"))

    # The app dies in the middle of a session.
    dav.slow = 0
    answer = hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
    root = (re.search(r"document_id=([^,\s]*)", shell(ROADS)) or [None, "0:"])[1]
    dav.away = True
    write("Aufsatz.txt", "beim Absturz unterwegs")
    unsaved("0 [Aufsatz.txt] UNREACHABLE lost=false")
    other = "com.android.chrome"
    hook("kiosk", f"--es package {other} --ei minutes 10")
    kept = until(lambda: tablet.state().get("lock_task") == 1, 20)
    check("signed in, a file on its way, an app in a kiosk", answer == "ok" and kept and until(lambda: tablet.on_top(other), 20), (answer, kept))
    old = shell(f"pidof {APP}").split()[:1]
    # On the tablet itself: the app closes USB debugging when it starts, and adb is gone for some seconds.
    shell("mkdir -p /data/local/tmp/died; setsid sh -c 'for i in 1 2 3 4 5 6 7 8 9 10 11 12; do screencap -p /data/local/tmp/died/$i.png; sleep 1; done' >/dev/null 2>&1 &")
    time.sleep(2)
    shell(f"kill -9 {' '.join(old)}")
    time.sleep(15)
    back = until(lambda: tablet.state().get("lock_task") is not None and shell(f"pidof {APP}").split()[:1] != old, 40)
    if not back:
        tablet.adb("kill-server")
        back = until(lambda: tablet.state().get("lock_task") is not None, 60)
    check("it starts again by itself", back)
    tablet.root()
    if "GUPPY_AFTER_START" in os.environ:
        hook(os.environ["GUPPY_AFTER_START"])  # what two_networks.py has set is lost with the app
    for at in range(1, 13):
        with open(f"{tablet.OUT}/06-died-{at:02}.png", "wb") as f:
            f.write(tablet.adb("exec-out", f"cat /data/local/tmp/died/{at}.png", raw=True))
    print(f"note  in front afterwards: {[line.strip() for line in shell('dumpsys activity activities').splitlines() if 'ResumedActivity' in line][:1]}")
    check("the kiosk holds", until(lambda: tablet.state().get("lock_task") == 1, 20), tablet.state())
    check("nobody is signed in", "No result" in shell(ROADS), shell(ROADS))
    shell("input keyevent HOME")
    check("the start screen says it", says("You are no longer signed in.", "Du bist nicht mehr angemeldet."), tablet.said())
    check("and that a file is lost, without its name", hook("unsaved") == "0 [] null lost=true" and not tablet.find("Aufsatz.txt") and not tablet.find(USER), tablet.said())
    tablet.shot("06-after-the-app-died")
    leave_traces()
    hook("kiosk_end")
    shell("input keyevent HOME")
    empty = "Empty the tablet" if says("Empty the tablet", "Tablet leeren") and tablet.find("Empty the tablet") else "Tablet leeren"
    check("without the kiosk nobody goes on without signing in", tablet.find(empty) and until(lambda: tablet.state().get("lock_task") == 1, 20), tablet.said())
    tablet.shot("06-cut-off")
    shell(f"monkey -p {VIEWER} -c android.intent.category.LAUNCHER 1; input keyevent APP_SWITCH")
    time.sleep(3)
    check("not to the apps either", until(lambda: tablet.on_top("HomeActivity") and tablet.find(empty), 8), tablet.said())
    tablet.tap(empty)
    time.sleep(1)
    until(tablet.reset_done, 120)
    until(lambda: tablet.on_top("FilesActivity"), 30)
    time.sleep(5)
    shell("input keyevent HOME")
    check("a guest finds an empty tablet", is_clean())
    check("the next person reads nothing about it", until(lambda: tablet.find("My files", "Meine Dateien", "Sign in", "Anmelden"), 20) and not any("no longer" in word or "nicht mehr" in word for word in tablet.said()), tablet.said())
    left = shell(f"grep -rl 'vom Tablet\\|im Funkloch\\|beim Absturz\\|von selbst\\|kurz vor dem\\|zu lange\\|{PASSWORD}' /data/data/{APP} /data/user_de/0/{APP} /sdcard 2>/dev/null")
    check("nothing of it is left on the tablet", left.strip() == "", left)
shutil.rmtree(ROOT)
