#!/usr/bin/env python3
"""A WebDAV server and the checks of "Meine Dateien" for the emulator test.

    files.py      (called by run.sh; netdrives.json must name dav://10.0.2.2:8765/)

Prints "ok" and "FAIL" lines as run.sh does. Only the standard library is needed.
"""
import base64
import email.utils
import hashlib
import http.server
import os
import pathlib
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import urllib.parse

import tablet

APP = "io.github.wi_wissen.goldfish"
PORT = 8765
USER, PASSWORD = "mia", "drive-password"
ROOT = pathlib.Path(tempfile.mkdtemp(prefix="guppy-dav-"))
signed_in = 0
away = False        # connections break while a file is sent
slow = 0            # seconds until a file is taken
root = "0:"


class Dav(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def path_of(self, address):
        names = [n for n in urllib.parse.unquote(urllib.parse.urlsplit(address).path).split("/") if n]
        assert ".." not in names
        return ROOT.joinpath(*names)

    def answer(self, code, body=b"", **headers):
        self.send_response(code)
        for name, value in headers.items():
            self.send_header(name.replace("_", "-"), value)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def tag(self, path):
        return '"' + hashlib.sha256(path.read_bytes()).hexdigest()[:16] + '"'

    def handle_one(self):
        global signed_in
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        wanted = "Basic " + base64.b64encode(f"{USER}:{PASSWORD}".encode()).decode()
        if self.headers.get("Authorization") != wanted:
            return self.answer(401, WWW_Authenticate='Basic realm="e2e"')
        signed_in += 1
        path = self.path_of(self.path)
        if self.command == "PUT" and away:
            self.close_connection = True
            return self.connection.shutdown(socket.SHUT_RDWR)
        if self.command == "PUT":
            time.sleep(slow)
            if self.headers.get("If-None-Match") == "*" and path.exists():
                return self.answer(412)
            match = self.headers.get("If-Match")
            if match and (not path.exists() or match != self.tag(path)):
                return self.answer(412)
            path.write_bytes(body)
            return self.answer(201)
        if self.command == "MKCOL":
            path.mkdir()
            return self.answer(201)
        if not path.exists():
            return self.answer(404)
        if self.command == "PROPFIND":
            shown = [path] + (sorted(path.iterdir()) if path.is_dir() and self.headers.get("Depth") == "1" else [])
            return self.answer(207, ('<?xml version="1.0"?><multistatus xmlns="DAV:">' + "".join(map(self.entry, shown)) + "</multistatus>").encode(),
                               Content_Type="application/xml")
        if self.command == "GET":
            data, start = path.read_bytes(), 0
            wanted_range = self.headers.get("Range", "")
            if wanted_range.startswith("bytes="):
                start = int(wanted_range[6:].split("-")[0])
                return self.answer(206, data[start:], Content_Range=f"bytes {start}-{len(data) - 1}/{len(data)}", ETag=self.tag(path))
            return self.answer(200, data, ETag=self.tag(path))
        if self.command == "DELETE":
            shutil.rmtree(path) if path.is_dir() else path.unlink()
            return self.answer(204)
        if self.command == "MOVE":
            path.rename(self.path_of(self.headers["Destination"]))
            return self.answer(201)
        return self.answer(405)

    do_GET = do_PUT = do_PROPFIND = do_MKCOL = do_DELETE = do_MOVE = handle_one

    def entry(self, path):
        href = "/" + urllib.parse.quote(str(path.relative_to(ROOT)).removeprefix("."))
        date = email.utils.formatdate(path.stat().st_mtime, usegmt=True)
        kind = "<resourcetype><collection/></resourcetype>" if path.is_dir() else \
            f"<resourcetype/><getcontentlength>{path.stat().st_size}</getcontentlength><getetag>{self.tag(path)}</getetag>"
        return (f"<response><href>{href}</href><propstat><prop>{kind}<getlastmodified>{date}</getlastmodified></prop>"
                "<status>HTTP/1.1 200 OK</status></propstat></response>")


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


def document(path):
    # The id of the drive changes with every sign-in.
    return f"content://{APP}.files/document/" + urllib.parse.quote(root + path, safe="")


ROADS = f"content query --uri content://{APP}.files/root"
big = bytes(range(256)) * 12_000                  # 3 MB, read in pieces
(ROOT / "Aufsatz.txt").write_text("vom Laptop\n")
(ROOT / "Physik").mkdir()
(ROOT / "Physik" / "Bild.bin").write_bytes(big)
(ROOT / ".goldfish.json").write_text('{"style": "dark", "wallpaper": "beach"}')
threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", PORT), Dav).serve_forever, daemon=True).start()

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
    shell(f"echo 'vom Tablet' | content write --uri '{document('Aufsatz.txt')}'")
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
    search = next((it for it in ("Search", "Suchen", "Suche") if tablet.find(it)), None)
    if check("and a search", search, tablet.said()):
        tablet.tap(search)
        shell("input text bild; input keyevent ENTER")
        check("which finds a file in a folder", tablet.sees("Bild.bin", seconds=30) and not tablet.find("Aufsatz.txt"), tablet.said())
        tablet.shot("06-files-search")
    hook("kiosk", f"--es package com.android.chrome,{APP}")
    time.sleep(3)
    my_files()
    tablet.tap("E2E")
    check("in a kiosk that names it too", until(lambda: tablet.on_top("documentsui")) and tablet.sees("Aufsatz.txt"), tablet.said())
    hook("kiosk_end")
    time.sleep(3)
    my_files()
    tablet.tap("E2E")
    tablet.sees("Aufsatz.txt")
    answer = hook("sign_out")
    check("sign-out", answer == "ok", answer)
    check("and the open window shows nothing any more", until(lambda: not tablet.find("Aufsatz.txt", "Physik")), tablet.said())
    shell("input keyevent HOME")
    check("and light again without", until(lambda: "no" in shell("cmd uimode night")), shell("cmd uimode night"))
    check("no car mode is left", "no" in shell("cmd uimode car"), shell("cmd uimode car"))
    check("the picture goes with the person", until(lambda: "lilies" not in hook("theme")), hook("theme"))
    check("the drive is gone", "No result" in shell(ROADS), shell(ROADS))
    text = shell(f"content read --uri '{document('Aufsatz.txt')}'")
    check("and its files are closed", "vom Tablet" not in text, text)
    answer = hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
    text = shell(f"content read --uri '{document('Aufsatz.txt')}'")
    check("the old address stays closed after the next sign-in", answer == "ok" and "vom Tablet" not in text, answer + text)
    # A drive that is away, slow and back again.
    essay = ROOT / "Aufsatz.txt"
    root = (re.search(r"document_id=([^,\s]*)", shell(ROADS)) or [None, "0:"])[1]

    def write(text):
        shell(f"echo '{text}' | content write --uri '{document('Aufsatz.txt')}'")

    def says(*words):
        return tablet.sees(*words, seconds=30)

    def unsaved(wanted, seconds=40):
        return until(lambda: hook("unsaved") == wanted, seconds)

    shell("input keyevent HOME")
    away = True
    write("im Funkloch")
    check("a file the drive did not take is known", unsaved("0 [Aufsatz.txt] UNREACHABLE lost=false"), hook("unsaved"))
    text = shell(f"content read --uri '{document('Aufsatz.txt')}'")
    check("and is not lost", text == "im Funkloch\n" and essay.read_text() == "vom Tablet\n", text)
    check("the start screen names it", says("Try again", "Erneut versuchen") and says("Aufsatz.txt"), tablet.said())
    tablet.shot("06-files-not-saved")
    answer = hook("sign_out")
    check("no sign-out that loses it", answer == "busy", answer)
    away, slow = False, 20  # so slow that the tablet, which tries again by itself, is not faster than the tap
    again = "Try again" if tablet.find("Try again") else "Erneut versuchen"
    tablet.tap(again)
    check("sent again to a slow drive", unsaved("1 [] null lost=false", 5), hook("unsaved"))
    check("and stored", unsaved("0 [] null lost=false") and essay.read_text() == "im Funkloch\n", essay.read_text())
    slow, away = 0, True
    write("diesmal von selbst")  # longer than the text before: "content write" does not shorten a file
    check("away once more", unsaved("0 [Aufsatz.txt] UNREACHABLE lost=false"), hook("unsaved"))
    time.sleep(20)  # several tries
    check("the sign stays while the tablet tries again", hook("unsaved") == "0 [Aufsatz.txt] UNREACHABLE lost=false", hook("unsaved"))
    # An exam without files stops Android's file app and clears what it keeps. The waiting file is not there.
    hook("kiosk", "--es package com.android.chrome")
    time.sleep(8)
    check("nor does an exam lose it", hook("unsaved") == "0 [Aufsatz.txt] UNREACHABLE lost=false", hook("unsaved"))
    hook("kiosk_end")
    time.sleep(3)
    away = False
    check("stored without a touch", unsaved("0 [] null lost=false", 75) and essay.read_text() == "diesmal von selbst\n", essay.read_text())
    slow = 6
    check("the sign is gone", until(lambda: tablet.find("Meine Dateien", "My files") and not tablet.find(again), 20), tablet.said())

    def reset():
        """Seconds until the tablet is ready, and whether nobody saw anything but the cover meanwhile."""
        start = time.monotonic()
        hook("reset")
        time.sleep(1.5)
        covered = tablet.on_top("HomeActivity")
        until(tablet.reset_done, 120)
        return time.monotonic() - start, covered

    write("kurz vor dem Reset")
    took, covered = reset()
    check("a reset waits for a slow drive", essay.read_text() == "kurz vor dem Reset\n" and hook("unsaved") == "0 [] null lost=false",
          f"{took:.0f} s {essay.read_text()} {hook('unsaved')}")
    check("behind the cover", covered)
    slow = 0
    answer = hook("sign_in", f"--es user {USER} --es password {PASSWORD}")
    root = (re.search(r"document_id=([^,\s]*)", shell(ROADS)) or [None, "0:"])[1]
    slow = 90
    write("zu lange")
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
    left = shell(f"grep -rl 'vom Tablet\\|im Funkloch\\|von selbst\\|kurz vor dem\\|zu lange\\|{PASSWORD}' /data/data/{APP} /data/user_de/0/{APP} /sdcard 2>/dev/null")
    check("nothing of it is left on the tablet", left.strip() == "", left)
shutil.rmtree(ROOT)
