#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Websites in windows of their own, on an emulator.

    GUPPY_APK=… webapps.py        (on a fresh emulator)

The websites are pages of this computer. The emulator sees it as 10.0.2.2, the school's website. The names below
"localhost" lead here too, through adb: WebView resolves all of them to the tablet itself. What counts is what arrives
at the server: a page that was refused is never asked for.
"""
import base64
import http.server
import json
import os
import re
import struct
import threading
import time
import urllib.parse
import zlib

import tablet
from tablet import APP, Node, Picture, adb, check, close, end, find, hook, on_top, reset_done, said, say, set_up, shell, shot, state, until

PORT = 8767
OWN = f"http://10.0.2.2:{PORT}"
LISTED = f"http://login.localhost:{PORT}"
VIDEO = f"http://video.localhost:{PORT}"
FOREIGN = f"http://foreign.localhost:{PORT}"
WINDOW = "webapp.WebAppActivity"
API = int(os.environ["GUPPY_API"])
MARK = "guppy-e2e-sign-in"
COLOR = (0x20, 0x40, 0x60)
layouts = {}     # title of a page: what it has said about its parts
asked = []       # (host, method, path, cookie, body)
lock = threading.Lock()


looked = {}      # the last look, with what it says about the windows


def nodes():
    """The screen as an accessibility service reads it, such as TalkBack: this also proves that WebView tells it."""
    text = shell(f"am broadcast -n {APP}/.E2eWebReceiver --ez read true")
    found = re.search(r'data="([^"]*)"', text)
    global looked
    looked = json.loads(base64.b64decode(found.group(1))) if found else {"error": text}
    return [Node(it) for it in looked.get("nodes", [])]


tablet.nodes = nodes


def in_page(label):
    """The place of a part of the page on the screen, as the page itself has said, if it is the one that is shown."""
    words = set(said())
    if not on_top(WINDOW) or "Try again" in words:
        return None  # a page of the app stands in front of it
    # WebView always gives the title. The start page has links that are called like the other pages.
    title = next((it for it in ["Start page", *layouts] if it in words and it in layouts), None)
    parts = {it[0].strip(): it[1:] for it in layouts[title]["parts"]} if title else {}
    part = parts.get(label)
    if not part and "IFRAME" in parts and "Player" in layouts:
        inside = next((it for it in layouts["Player"]["parts"] if it[0].strip() == label), None)
        part = inside and [inside[1] + parts["IFRAME"][2] + 2, inside[2] + parts["IFRAME"][3] + 2]
    if not part:
        return None
    picture = Picture()
    # Below the status bar, which has the colour of the website.
    top = next((y for y in range(0, 200) if not close(picture.at(picture.width // 2, y), COLOR, 12)), 0)
    scale = layouts[title]["scale"]
    return int(part[0] * scale), int(part[1] * scale) + top


def sees(*labels, seconds=20):
    return until(lambda: tablet.find(*labels) or any(in_page(it) for it in labels), seconds)


def tap(label, seconds=20):
    end_of_wait = time.monotonic() + seconds
    while True:
        place = in_page(label)
        if not place:
            found = tablet.find(label)
            place = found and (found.x, found.y)
        if place:
            shell(f"input tap {place[0]} {place[1]}")
            time.sleep(1)
            return True
        if time.monotonic() > end_of_wait:
            return check(f'"{label}" is on the screen', False, f"{said()} {list(layouts)}")


def png():
    """A green square of 192 pixels."""
    def part(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    rows = (b"\0" + b"\x20\xa0\x40" * 192) * 192
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", 192, 192, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows)) + part(b"IEND", b"")


# Every page tells where its parts are, whenever it is shown. WebView gives an accessibility service that is no screen
# reader the texts of a page only now and then.
REPORT = """<script>function report(){var b=[];document.querySelectorAll('a,button,input,p,h3,iframe').forEach(function(e){
var r=e.getBoundingClientRect();b.push([e.getAttribute('aria-label')||e.textContent||e.tagName,r.left+r.width/2,r.top+r.height/2,r.left,r.top])});
var x=new XMLHttpRequest();x.open('POST','/layout');x.send(JSON.stringify({title:document.title,scale:devicePixelRatio,parts:b}))}
addEventListener('pageshow',function(){setTimeout(report,300)})</script>"""


def page(title, body):
    return (f"<!doctype html><html><head><title>{title}</title><meta name=viewport content='width=device-width'>"
            "<meta name=theme-color content='#204060'><link rel=manifest href=/manifest.json><style>body{font:20px sans-serif;margin:16px}a,button,input{display:inline-block;margin:6px;"
            f"padding:10px;font-size:18px}}iframe{{width:90%;height:130px}}</style></head><body><h3>{title}</h3>{body}{REPORT}</body></html>").encode()


START = f"""
<a href=/inside>Inside</a> <a href={FOREIGN}/link>Foreign link</a> <a href=/to-foreign>Redirect</a>
<a href={LISTED}/listed>Listed link</a> <a href={FOREIGN}/blank target=_blank>Foreign window</a>
<a href=/inside target=_blank>Own window</a> <a href="intent://x#Intent;action=android.settings.SETTINGS;end">Other app</a>
<a href=file:///sdcard/Download/>Local file</a><br>
<button onclick="location.href='{FOREIGN}/script'">Script</button>
<button onclick="window.open('{LISTED}/popup')">Popup</button>
<form method=post action={FOREIGN}/post style=display:inline><button>Foreign form</button></form>
<form method=post action=/post-on style=display:inline><button>Form redirect</button></form>
<a href=/file>Download</a> <a href=/files>Files</a> <a href=/secret>Secret</a> <a href=/frames>Frames</a> <a href=/long>Long</a>
<button onclick="let a=document.createElement('a');a.href=window.URL.createObjectURL(new Blob(['x']));a.download='x.txt';a.click()">Made here</button>
<p id=out>not signed in</p>
<script>onmessage=e=>{{if(e.origin=='{LISTED}'){{document.getElementById('out').textContent='signed in by '+e.data;fetch('/told');report()}}}}</script>"""


class Web(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def answer(self, code, body=b"", kind="text/html; charset=utf-8", **headers):
        self.send_response(code)
        for name, value in {"Content-Type": kind, "Cache-Control": "no-store", **headers}.items():
            self.send_header(name.replace("_", "-"), value)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        self.do_GET()

    def do_GET(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        path = urllib.parse.urlsplit(self.path).path
        host = self.headers.get("Host", "").split(":")[0]
        if path == "/layout":
            layouts[json.loads(body)["title"]] = json.loads(body)
            return self.answer(204)
        with lock:
            asked.append((host, self.command, path, self.headers.get("Cookie", ""), body))
        if path == "/start":
            return self.answer(200, page("Start page", START), Set_Cookie=f"session={MARK}; Max-Age=86400")
        if path == "/to-foreign":
            return self.answer(302, Location=f"{FOREIGN}/redirected")
        if path == "/post-on":
            return self.answer(307, Location=f"{FOREIGN}/posted")
        if path == "/popup":
            return self.answer(200, page("Popup", "<button onclick=\"opener.postMessage('the popup','*');window.close()\">Finish</button>"))
        if path == "/frames":
            return self.answer(200, page("Frames", f"<iframe src={VIDEO}/player></iframe>"))
        if path == "/player":
            return self.answer(200, page("Player", f"<a href={FOREIGN}/from-frame>Surf</a>"))
        if path == "/file":
            return self.answer(200, b"from the website\n", "text/plain", Content_Disposition='attachment; filename="aufgabe.txt"')
        if path == "/files":
            return self.answer(200, page("Files", "<form method=post action=/upload enctype=multipart/form-data><input type=file name=f aria-label=Choose>"
                                                  "<button>Send</button></form>"))
        if path == "/long":
            return self.answer(200, page("Long page", "".join(f"<p>Line {i}</p>" for i in range(1, 80))))
        if path == "/secret":
            if self.headers.get("Authorization") == "Basic bWlhOmdlaGVpbQ==":  # mia:geheim
                return self.answer(200, page("Secret page", "open"))
            return self.answer(401, page("Refused", ""), WWW_Authenticate='Basic realm="e2e"')
        if path == "/manifest.json":
            return self.answer(200, b'{"icons": [{"src": "/icon.png", "sizes": "192x192", "type": "image/png"}]}', "application/json")
        if path == "/icon.png":
            return self.answer(200, png(), "image/png")
        return self.answer(200, page(path[1:].capitalize() or "Root", "content"))


def seen(path, host=None):
    with lock:
        return [it for it in asked if it[2] == path and (host is None or it[0] == host)]


def forget():
    with lock:
        asked.clear()


def arrives(path, host=None, seconds=20):
    return until(lambda: seen(path, host), seconds)


def bridge():
    """The names below "localhost" lead to this computer. Every new connection of adb needs it again."""
    adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")


def open_start(name="Schule"):
    """From the start screen, as a pupil does."""
    shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    tap(name)
    return until(lambda: on_top(WINDOW), 15)


def fresh_start():
    """Closes the window and opens it again: it begins with the start page and keeps the sign-in."""
    shell(f"am broadcast -n {APP}/.E2eWebReceiver --ez close true")
    forget()
    open_start()
    arrives("/start", seconds=10)
    sees("Inside", seconds=15)


def pull(down=0.6):
    """A finger from the top of the page downwards."""
    size = re.search(r"(\d+)x(\d+)", shell("wm size").splitlines()[-1])
    width, height = int(size.group(1)), int(size.group(2))
    shell(f"input swipe {width * 9 // 10} {height // 4} {width * 9 // 10} {int(height * (0.25 + down))} 600")


def refused(name, button, path, on_the_way=None):
    """A tap that must not lead to the foreign website."""
    fresh_start()
    forget()
    tap(button)
    if on_the_way:
        check(f"{name}: the way there is asked", arrives(on_the_way, seconds=10))
    time.sleep(3)
    check(f"{name}: the foreign website is never asked", not seen(path), asked)
    check(f"{name}: the page stays", on_top(WINDOW) and sees("Inside", seconds=10), said())


def block(name, on, sites=None):
    text = shell(f"am broadcast -n {APP}/.E2eWebReceiver --es block {name} --ez on {str(on).lower()}" + (f" --es sites {sites}" if sites else ""))
    return 'data="true"' in text


def pid(process=""):
    return shell(f"pidof {APP}{process}").strip()


def left_over():
    return shell(f"grep -rl {MARK} /data/data/{APP} /data/user_de/0/{APP} /sdcard 2>/dev/null").strip()


threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", PORT), Web).serve_forever, daemon=True).start()

say("Setup")
set_up({
    "device.json": {"room": "e2e", "number": "09"},
    "admin.json": {"password": "e2e-password"},
    "desktop.json": {"bookmarks": [{"title": "Schule", "url": f"{OWN}/start"}, {"title": "Online", "url": "http://example.com/"},
                                   {"title": "Im Browser", "url": f"{OWN}/browser"}]},
    "android.json": {"web_apps": [{"url": f"{OWN}/start", "hosts": ["login.localhost"]}, {"url": f"{OWN}/browser", "open": "browser"},
                                  {"url": f"{OWN}/extra", "name": "Nur Tablet"}]},
}, os.environ["GUPPY_APK"])
# The touchscreen of the emulator says that it is for a stylus, too. So Google's keyboard on Android 16 can lay its page
# "Try out your stylus" over a text field and swallow what is typed. With this setting it does not.
shell("settings put secure stylus_handwriting_enabled 0")
check("the first reset is done", until(reset_done, 90), state())
check("without anything left", not state().get("reset_failures"), state())
bridge()
check("the icon of the website is fetched", arrives("/icon.png", seconds=60), asked)
check("and kept", until(lambda: ".png" in shell(f"ls /data/data/{APP}/files/site-icons"), 15), shell(f"ls -la /data/data/{APP}/files/site-icons"))
time.sleep(2)
shot("webapps-start")
names = said()
check("bookmarks and the entry for tablets are on the start screen", all(it in names for it in ("Schule", "Im Browser", "Nur Tablet")), names)

say("A window of its own")
main = pid()
check("a tap opens it", open_start(), shell("dumpsys activity activities | grep ResumedActivity"))
check("the page is loaded", arrives("/start"), asked)
if not check("and shown", sees("Inside", seconds=30), str(looked)):
    end()  # nothing below could work
shot("webapps-window")
check("the status bar has the colour of the website", close(Picture().at(5, 5), COLOR, 12), Picture().at(5, 5))
check("in a process of its own", pid(":web") not in ("", main), pid(":web"))
tasks = shell("dumpsys activity | grep -i description")
check("with its name among the recent apps", "Schule" in tasks, tasks[:1500])
check("the window has no controls of its own", not {"Reload", "Back", "Schule"} & set(said()), said())
forget()
pull(0.1)
time.sleep(2)
check("pulling a little does nothing", not seen("/start"), asked)
pull()
check("pulling down loads the page again", arrives("/start", seconds=10), asked)
sees("Inside")
forget()
tap("Long")
sees("Line 1", seconds=15)
shell("input swipe 600 900 600 300 300")
time.sleep(1)
forget()
shell("input swipe 600 400 600 700 300")
time.sleep(2)
check("scrolling back up does not", not seen("/long"), asked)
shell("input keyevent KEYCODE_BACK")
sees("Inside")
forget()
tap("Inside")
check("a link inside works", arrives("/inside", "10.0.2.2"), asked)
shell("input keyevent KEYCODE_BACK")
check("back works", sees("Foreign link", seconds=15), said())
shell("input keyevent KEYCODE_BACK")
check("at the first page it leads to the start screen", until(lambda: on_top("HomeActivity"), 10), shell("dumpsys activity activities | grep ResumedActivity"))
open_start()

say("Staying inside")
refused("a link", "Foreign link", "/link")
forget()
tap("Foreign link")
check("a note says why", sees("foreign.localhost does not belong to Schule.", seconds=10), said())
refused("a redirect", "Redirect", "/redirected", "/to-foreign")
refused("a script", "Script", "/script")
refused("a new window", "Foreign window", "/blank")
refused("a form", "Foreign form", "/post")
refused("another app", "Other app", "-")
refused("a file of the tablet", "Local file", "-")
fresh_start()
forget()
tap("Form redirect")
check("a form with a redirect is sent", arrives("/post-on"), asked)
time.sleep(3)
check("but the window comes back to the website", on_top(WINDOW) and sees("Inside", seconds=15), said())
fresh_start()
tap("Listed link")
check("a listed website opens", arrives("/listed", "login.localhost") and sees("Listed", seconds=10), said())
fresh_start()
forget()
tap("Own window")
check("a new window of the website opens", arrives("/inside") and until(lambda: not find("Foreign link"), 10), said())
shell("input keyevent KEYCODE_BACK")
check("and back closes it", sees("Foreign link", seconds=10), said())
tap("Popup")
check("a window to sign in opens", arrives("/popup", "login.localhost") and sees("Finish", seconds=10), said())
time.sleep(1)
tap("Finish")
check("and tells the page that opened it", arrives("/told", seconds=10) and sees("signed in by the popup", seconds=10), said())
fresh_start()
forget()
tap("Frames")
check("a page may use a frame of another website", arrives("/player", "video.localhost") and sees("Surf", seconds=15), said())
tap("Surf")
time.sleep(3)
check("a tap in that frame leads nowhere", not seen("/from-frame"), asked)

say("Files")
fresh_start()
forget()
tap("Download")
downloads = "/sdcard/Download/aufgabe.txt"
check("a download is where the browser puts it", until(lambda: "from the website" in shell(f"cat {downloads}"), 20), shell("ls -la /sdcard/Download"))
check("with the sign-in", any(MARK in it[3] for it in seen("/file")), seen("/file"))


def finger(x, y):
    """The file dialog listens to fingers only, and "input tap" of Android 11 does not say that it is one: there at the
    touchscreen of the emulator."""
    if API >= 33:
        shell(f"input tap {x} {y}")
        return
    for down in (1, 0):
        adb("emu", "event", "mouse", str(x), str(y), "0", str(down))
        time.sleep(0.1)


def upload(name):
    fresh_start()
    tap("Files")
    if not arrives("/files"):
        return check(name, False, asked)
    tap("Choose")  # the page knows its place, also when WebView tells nothing but the title
    if not until(lambda: on_top("documentsui"), 15):
        return check(name, False, shell("dumpsys activity activities | grep ResumedActivity") + str(said()))
    if not sees("aufgabe.txt", seconds=8):
        tap("Show roots")
        tap("Downloads")
    for _ in range(4):  # the list may still be moving
        row = tablet.find("aufgabe.txt")
        if row:
            finger(row.x, row.y)
        if until(lambda: on_top(WINDOW), 6):
            break
    forget()
    tap("Send")
    return check(name, arrives("/upload") and b"from the website" in seen("/upload")[-1][4], asked)


def write(text, shown=None):
    """As a person does, who waits for the keyboard and looks at what stands there: on Android 16 keys get lost while
    Google's keyboard is starting (docs/STATUS.md)."""
    for _ in range(2):
        if not until(lambda: "mInputShown=true" in shell("dumpsys input_method"), 10):
            print("note  no keyboard is on the screen", flush=True)
        time.sleep(1)
        shell(f"input text {text}")
        if until(lambda: find(shown or text), 5):
            return
        # Google's keyboard can lay a page of its own over the field ("Try out your stylus"), which only a picture shows.
        print(f"note  the field does not hold what was typed, once more: {said()}", flush=True)
        shot(f"webapps-typing-{text}")


tap("Made here")
check("a file the page makes itself gets a note", sees("This file cannot be saved here.", seconds=10), said())
upload("a file can be chosen and sent")
fresh_start()
tap("Secret")
check("the password of a website is asked for", sees("10.0.2.2 asks for a username and a password.", seconds=15), said())
write("mia")
shell("input keyevent KEYCODE_ENTER")  # leads to the password
check("the username stays as it was typed", sees("mia", seconds=5) and not find("Mia"), said())
write("geheim", "•" * 6)
shell("input keyevent KEYCODE_ENTER")
check("and opens it", sees("Secret page", seconds=15), said())

say("With the classroom")
fresh_start()
hook("lock")
check("the lock page covers the window", until(lambda: on_top("HomeActivity"), 15) and state().get("locked_page"), state())
hook("unlock")
check("afterwards the window is back", until(lambda: on_top(WINDOW), 15), shell("dumpsys activity activities | grep ResumedActivity"))
tap("Listed link")
sees("Listed", seconds=15)
check("the web filter is on", block("webfilter", True, "login.localhost"))
check("and covers the open page", sees("Blocked by the web filter", seconds=15), said())
shot("webapps-filter")
forget()
block("webfilter", False)
check("afterwards the page is back", arrives("/listed") and sees("Listed", seconds=20), said())
block("webfilter", True, "login.localhost")
sees("Blocked by the web filter", seconds=15)
forget()
tap("Try again")
check("trying again leads to a page that is allowed", arrives("/start") and not seen("/listed"), asked)
refused("a link to a filtered page", "Listed link", "/listed")
block("webfilter", False)
check("a website of the internet opens", open_start("Online") and sees("Example Domain", seconds=30), said())
check("the internet is blocked", block("internet", True))
time.sleep(3)
pull()
check("the window has none either", sees("The page cannot be reached", seconds=40), said())
check("the school's website still opens", open_start() and sees("Inside", seconds=15), said())
fresh_start()
check("and loads", seen("/start"), asked)
block("internet", False)

say("Kiosk")
hook("kiosk", f"--es package {OWN}/start --ei minutes 5")
check("the kiosk with only this website is on", until(lambda: state().get("lock_task") == 1, 15), state())
check("which opens by itself", until(lambda: on_top(WINDOW), 20) and sees("Inside", seconds=20), said())
shell("input keyevent KEYCODE_HOME")
time.sleep(6)
check("but not again when somebody goes home", not on_top(WINDOW), shell("dumpsys activity activities | grep ResumedActivity"))
names = said()
check("the start screen has nothing else", "Schule" in names and not {"Online", "Nur Tablet", "Im Browser"} & set(names), names)
forget()
check("it opens", open_start() and sees("Inside", seconds=20), said())
shot("webapps-kiosk")
refused("a link in the kiosk", "Foreign link", "/link")
fresh_start()
tap("Files")
arrives("/files")
tap("Choose")
check("no file can be chosen in a kiosk without \"Meine Dateien\"", not until(lambda: on_top("documentsui"), 6), shell("dumpsys activity activities | grep ResumedActivity"))
hook("kiosk", f"--es package {OWN}/start,{APP} --ei minutes 5")
until(lambda: state().get("lock_task") == 1, 15)
time.sleep(1)
upload("a file can be chosen in a kiosk with it")
hook("kiosk_end")
check("the kiosk ends", until(lambda: state().get("lock_task") == 0, 15), state())

say("A crash, the browser, and forgetting")
open_start()
before, web = pid(), pid(":web")
shell(f"kill -9 {web}")
time.sleep(3)
check("a crash of the window leaves the app alone", pid() == before, f"{before} {pid()}")
open_start("Im Browser")
check("the entry for the browser opens there", until(lambda: seen("/browser") or not on_top(APP), 20) and not on_top(WINDOW), shell("dumpsys activity activities | grep ResumedActivity"))
forget()
check("the sign-in lasts", open_start() and until(lambda: any(MARK in it[3] for it in seen("/start")), 20), asked)
shell("input keyevent KEYCODE_HOME")
time.sleep(2)
check("and is on the tablet", left_over(), "the check itself does not work")
last = state().get("reset_time")
hook("reset")
check("the reset runs", until(lambda: state().get("reset_time") != last and reset_done(), 120), state())
check("without anything left", not state().get("reset_failures"), state())
check("the window is closed", WINDOW not in shell("dumpsys activity recents"), shell("dumpsys activity recents")[:1500])
check("its process has ended", not pid(":web"), pid(":web"))
check("no trace of the sign-in is left", not left_over(), left_over())
bridge()
forget()
check("the next one is not signed in", open_start() and arrives("/start") and not any(MARK in it[3] for it in seen("/start")), asked)
check("the app never went down", pid() == before, f"{before} {pid()}")
end()
