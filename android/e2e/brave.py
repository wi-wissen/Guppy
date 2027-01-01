#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Brave as the browser of a school: Guppy installs and updates it from its fixed address on GitHub, the settings of
android.json are in force, the web filter of a teacher too, and pupils can upload and save files.

    GUPPY_APK       the test build
    BRAVE_BEFORE    an older official BraveMonox64.apk
    GUPPY_OUT       directory for screenshots and logs (default: e2e-out)

For a fresh emulator (x86_64) with internet. Loads the real file from GitHub twice, about 400 MB each, so it is not for
every change.
"""
import http.server
import json
import os
import pathlib
import re
import subprocess
import tempfile
import threading
import time

from tablet import APP, Teacher, adb, boot_count, check, end, find, give_up, hook, nodes, on_top, reconnect, reset_done, said, say, school_key, set_up, shell, shot, state, until

BRAVE, CHROME = "com.brave.browser", "com.android.chrome"
FREE, BLOCKED = "free.guppy-e2e.example.org", "blocked.guppy-e2e.example.org"
ROOT = pathlib.Path(__file__).resolve().parents[2]
folder = tempfile.mkdtemp()
key = school_key(folder)

# The example of the website, only with the file for the processor of the emulator.
apps = json.loads((ROOT / "shared/config-fixtures/valid/android-brave.json").read_text())["apps"]
brave = next(it for it in apps if it["package"] == BRAVE)
brave["source"] = brave["source"].replace("Bravearm64Universal.apk", "BraveMonox64.apk")
with open(key, encoding="utf-8") as file:
    FILES = {
        "device.json": {"room": "e2e", "number": "01"},
        "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
        "classroom.json": {"private_key": file.read()},
        "android.json": {"apps": [brave]},
    }

# With a type, because without one Android asks first whether it should be a photo.
PAGES = {
    "/upload": "<style>input{position:fixed;inset:0;width:100%;height:100%;background:#fc0}</style>"
               "<input type=file accept=text/plain onchange=\"fetch('/chosen/'+this.files[0].name)\">",
    "/save": "<style>a{position:fixed;inset:0;background:#0cf}</style><a href=/paper.pdf download>save</a>",
}


class Web(http.server.BaseHTTPRequestHandler):
    """A website under every name. Writes down what was asked for."""
    asked = []

    def do_GET(self):
        Web.asked.append(self.headers.get("Host", "").split(":")[0] + self.path)
        paper = self.path == "/paper.pdf"
        self.send_response(200)
        self.send_header("Content-Type", "application/pdf" if paper else "text/html")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(b"%PDF-1.4 e2e" if paper else f"<title>e2e</title>{PAGES.get(self.path, '<h1>the website</h1>')}".encode())

    def log_message(self, *_):
        pass


def visit(site, page, browser=BRAVE):
    shell(f"am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'http://{site}:{web.server_port}{page}' {browser}")


def arrives(site, seconds=20, browser=BRAVE):
    """Opens a new page of the site as a link would, and says whether the website was asked for it."""
    page = f"/{time.time():.2f}"
    visit(site, page, browser)
    return until(lambda: site + page in Web.asked, seconds)


def in_force(test, seconds=20):
    return until(test, seconds)


def version():
    found = re.search(r"versionCode=(\d+)", shell(f"dumpsys package {BRAVE}"))
    return int(found[1]) if found else None


def result():
    """What the last search for updates says about Brave; None while it runs."""
    found = re.search(r'data="(.*)"', shell(f"am broadcast -n {APP}/.E2eAppsReceiver --es do state"), re.S)
    try:
        now = json.loads(found[1]) if found else {}
    except ValueError:
        now = {}
    return None if now.get("running") is not False else now.get("results", {}).get(BRAVE)


def opens_links():
    found = re.search(r"packageName=(\S+)", shell("cmd package resolve-activity -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.org"))
    return found and found[1]


def welcome():
    """Brave greets everybody whose data are empty, so after every reset. No setting turns that off. Returns the pages."""
    pages = []
    for _ in range(6):
        time.sleep(6)       # each page comes with an animation
        shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null")
        button = re.search(r'resource-id="[^"]*:id/onboarding_(later|continue|start_browsing)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',
                           shell("cat /sdcard/ui.xml"))
        if button:
            pages.append(button[1])
            left, top, right, bottom = map(int, button.groups()[1:])
            shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
        elif "WelcomeOnboarding" not in shell("dumpsys activity activities | grep -m1 ResumedActivity"):
            break
    return pages


def suspended(package):
    return "suspended=true" in shell(f"dumpsys package {package} | grep -m1 'suspended='")


def tap_middle():
    size = re.search(r"cur=(\d+)x(\d+)", shell("dumpsys window displays"))
    shell(f"input tap {int(size[1]) // 2} {int(size[2]) // 2}")


def finger(x, y):
    """At the touchscreen of the emulator. The file dialog of Android 11 ignores "input tap", which is no finger to it."""
    for down in (1, 0):
        adb("emu", "event", "mouse", str(x), str(y), "0", str(down))
        time.sleep(0.1)


FILTER = {"mode": "block", "categories": [], "block": [BLOCKED], "allow": []}


def connect():
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(8):
        found = Teacher(key, "e2e-01")
        if until(lambda: found.state, 8):
            return found
        found.close()
    return give_up("the tablet lets the school key in",
                   shell("grep -i ':B7FC ' /proc/net/tcp /proc/net/tcp6; dumpsys power | grep -E 'mWakefulness=|mIsPowered='; dumpsys battery | head -6"))


def webfilter(on, **more):
    teacher.send(cmd="webfilter", on=on, **more)
    check(f"web filter {'on' if on else 'off'}", teacher.becomes("webfilter", on), teacher.state)


def node(pattern):
    shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null")
    found = re.search(pattern + r'[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', shell("cat /sdcard/ui.xml"))
    return found and ((int(found[1]) + int(found[3])) // 2, (int(found[2]) + int(found[4])) // 2)


def press(pattern, seconds=15):
    where = []
    if not until(lambda: where.append(node(pattern)) or where[-1], seconds):
        return False
    shell(f"input tap {where[-1][0]} {where[-1][1]}")
    time.sleep(2)
    return True


def bookmark(browser, title, site):
    """Opens a bookmark of the school from the menu, as a pupil does. Whether the website was asked."""
    page = f"/bookmark-{title.lower()}"
    Web.asked[:] = [it for it in Web.asked if it != site + page]
    visit(FREE, "/", browser)
    time.sleep(3)
    if find("Chrome notifications make things easier"):
        press(r'text="No thanks"')
    for step in (r'resource-id="[^"]*:id/menu_button"', r'text="Bookmarks[^"]*"'):
        if not press(step):
            print(f"note  {browser}: not found: {step}; there is {said()}")
            return None
    # The browser shows the folder that was open last, for a start "Mobile bookmarks". From there one goes up. Brave
    # writes the number of bookmarks behind the name.
    way = []
    for _ in range(6):
        seen = nodes()
        for words in (rf"{title}", r"School( \(\d+\))?"):
            target = next((it for it in seen if any(re.fullmatch(words, word) for word in it.words)), None)
            if target:
                break
        else:
            # The lower one of two: the upper one belongs to the page, not to the list.
            target = max((it for it in seen if "Go back" in it.words), key=lambda it: it.y, default=None)
        if not target:
            break
        way.append((sorted(target.words), target.x, target.y))
        shell(f"input tap {target.x} {target.y}")
        if title in target.words:
            return until(lambda: site + page in Web.asked, 15)
        time.sleep(3)
    print(f"note  {browser}: \"{title}\" not found; the way: {way}; there is {[(sorted(it.words), it.x, it.y) for it in nodes() if it.words]}")
    return None


def bookmarks(browser):
    check(f"{browser} has the bookmarks of the school", bookmark(browser, "Free", FREE), said())


def filtered(browser):
    check(f"{browser} does not pause", not suspended(browser))
    check(f"{browser}: a blocked website is not asked any more",
          in_force(lambda: not arrives(BLOCKED, 4, browser)) and not arrives(BLOCKED, 8, browser), Web.asked[-4:])
    check(f"{browser}: another one is", arrives(FREE, browser=browser), said())
    check(f"{browser}: the bookmark of a blocked website does not lead there", bookmark(browser, "Blocked", BLOCKED) is False, said())


web = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Web)
threading.Thread(target=web.serve_forever, daemon=True).start()
subprocess.run(["sudo", "-n", "sh", "-c", f"echo '10.0.2.2 {FREE} {BLOCKED}' >> /etc/hosts"], check=False)

FILES["desktop.json"] = {"bookmarks": [
    {"title": title, "url": f"http://{site}:{web.server_port}/bookmark-{title.lower()}"} for title, site in (("Free", FREE), ("Blocked", BLOCKED))]}

say("Guppy updates Brave")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
installed = adb("install", os.environ["BRAVE_BEFORE"])
before = version()
check("an older Brave is there", "Success" in installed and before, installed)
has_chrome = f"package:{CHROME}" in shell("pm list packages --user 0").split()
# The school also names Chrome, so that it stays.
both = {**FILES["android.json"], "kiosk": {"enabled": False, "packages": [CHROME]}}
set_up({**FILES, "android.json": both}, os.environ["GUPPY_APK"])
check("the search for updates ends", until(result, 600), shell("logcat -d -s Guppy:* | tail -20"))
check("Brave is new, from the fixed address of the school", result() == "UPDATED" and (version() or 0) > (before or 0), (result(), before, version()))
now = version()
if has_chrome:
    say("Brave beside Chrome")
    check("the reset ran", until(reset_done, 180), state())
    # Chrome hides once or twice until Android has noted its choice. Only what stays that way counts.
    def settled():
        return opens_links() == BRAVE and f"package:{CHROME}" in shell("pm list packages --user 0").split()
    end_of_wait, since = time.monotonic() + 180, None
    while time.monotonic() < end_of_wait and not (since and time.monotonic() - since > 45):
        since = (since or time.monotonic()) if settled() else None
        time.sleep(1)
    check("links open in Brave while Chrome is there", settled(), (opens_links(), shell("logcat -d -s Guppy:* | grep -i browser")))
    print("note  " + shell("logcat -d -s Guppy:* | grep 'default browser'").strip())
    shell(f"echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent {CHROME}")
    visit(FREE, "/")
    until(lambda: on_top(BRAVE), 60)
    welcome()
    teacher = connect()
    print('tries', shell('logcat -d -v time -s Guppy:* PupilService:* | tail -20'))
    end()
    check("every website opens in both", arrives(BLOCKED, 60) and arrives(BLOCKED, 60, CHROME), Web.asked[-4:])
    bookmarks(BRAVE)
    bookmarks(CHROME)
    webfilter(True, settings=FILTER)
    filtered(BRAVE)
    filtered(CHROME)
    webfilter(False)
    teacher.close()
    shell("rm /data/local/tmp/chrome-command-line")     # on this Android Brave obeys it too

say("Guppy installs Brave")
adb("shell", f"am broadcast -n {APP}/.E2eReceiver --es do remove")
until(lambda: not state().get("owner"), 30)
time.sleep(3)
check("Brave is gone", "Success" in adb("uninstall", BRAVE) and version() is None)
set_up(FILES, os.environ["GUPPY_APK"])
if has_chrome:  # somebody uses it while Brave is on its way
    until(reset_done, 180)
    shell("am start -n com.android.chrome/com.google.android.apps.chrome.Main")
check("the search for updates ends", until(result, 600), shell("logcat -d -s Guppy:* | tail -20"))
check("Brave is there", (result(), version()) == ("UPDATED", now), (result(), version()))
check("the reset ran", until(reset_done, 180), state())
if has_chrome:
    time.sleep(10)
    check("Chrome stays while somebody uses it", on_top(CHROME), shell("dumpsys activity activities | grep ResumedActivity"))
hook("reset")
time.sleep(3)
check("the next reset ran", until(reset_done, 180), state())
until(lambda: opens_links() == BRAVE, 60)
check("Android opens links in Brave", opens_links() == BRAVE, opens_links())
if has_chrome:
    check("Chrome, which the school has not listed, is hidden", CHROME not in shell("pm list packages --user 0"), shell("pm list packages --user 0 | grep -i chrome"))
check("Android still has its WebView", re.search(r"Current WebView package[^(]*\(name, version\): \(\S+, \S+\)", shell("dumpsys webviewupdate")), shell("dumpsys webviewupdate | head -20"))

say("The settings of the school")
shell("input keyevent HOME")
shell(f"monkey -p {BRAVE} -c android.intent.category.LAUNCHER 1")
until(lambda: on_top(BRAVE), 60)
time.sleep(15)
check("Brave does not ask to become the default browser", on_top(BRAVE), (shell("dumpsys activity activities | grep ResumedActivity"), said()))
shot("brave-0-welcome")
pages = welcome()
check("its welcome is short", len(pages) in (1, 2), (pages, said()))
page = f"/{time.time():.2f}"
shell(f"am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'http://{FREE}:{web.server_port}{page}'")
check("a link opens in Brave, without a question", until(lambda: on_top(BRAVE) and FREE + page in Web.asked, 90), (said(), Web.asked[-3:]))
shot("brave-1-first-start")
menu = find("Customize and control Brave")
if check("Brave has its menu", menu, said()):
    shell(f"input tap {menu.x} {menu.y}")
    time.sleep(3)
    words = said()
    shot("brave-2-menu")
    check("without wallet and AI chat", "New tab" in words and not {"Wallet", "Leo AI"} & set(words), words)
    shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null")
    entry = re.search(r'<node [^>]*text="New Private tab"[^>]*', shell("cat /sdcard/ui.xml"))
    check("no private tabs", not entry or 'enabled="false"' in entry[0], entry and entry[0])
    shell("input keyevent BACK")

say("Files of pupils")
shell("echo homework > /sdcard/Download/homework.txt; content call --uri content://media/ --method scan_volume --arg external_primary")
visit(FREE, "/upload")
until(lambda: FREE + "/upload" in Web.asked)
time.sleep(4)
tap_middle()
for answer in range(3):         # Android may ask for the camera or the files first
    if until(lambda: on_top("documentsui") or on_top("permissioncontroller"), 15) and on_top("documentsui"):
        break
    button = find("Allow", "Allow all", "While using the app")
    if button:
        shell(f"input tap {button.x} {button.y}")
if check("the file dialog opens", until(lambda: on_top("documentsui"), 20), (shell("dumpsys activity activities | grep ResumedActivity"), said())):
    taps = 0
    while taps < 3 and on_top("documentsui"):       # its list still moves when it has just opened
        time.sleep(3)
        chosen = find("homework.txt")
        if chosen:
            finger(chosen.x, chosen.y)
            taps += 1
            until(lambda: not on_top("documentsui"), 8)
    check("the homework is in it", taps, said())
    print(f"note  {taps} taps on the file")
    check("and reaches the website", until(lambda: FREE + "/chosen/homework.txt" in Web.asked),
          (Web.asked[-3:], shell("dumpsys activity activities | grep ResumedActivity"), said(), shell("logcat -d -t 400 | grep -iE 'chromium|SelectFile|DocumentsUI' | tail -8")))
shot("brave-3-upload")
visit(FREE, "/save")
until(lambda: FREE + "/save" in Web.asked)
time.sleep(4)
tap_middle()
for _ in range(3):      # the permission, where to, and whether to keep a file that came without encryption
    if until(lambda: find("Download", "Allow", "Keep"), 6):
        button = find("Download", "Allow", "Keep")
        shell(f"input tap {button.x} {button.y}")
check("a file can be saved", until(lambda: "paper.pdf" in shell("ls /sdcard/Download"), 20), (said(), shell("ls /sdcard/Download")))
shot("brave-4-save")

say("The web filter of a teacher")
teacher = connect()
check("before it every website opens", arrives(BLOCKED, 60), Web.asked[-4:])
webfilter(True, settings=FILTER)
filtered(BRAVE)
shot("brave-5-webfilter")
shell(f"kill -9 $(pidof {APP})")
time.sleep(10)
check("it holds when Guppy has crashed", not arrives(BLOCKED, 8), Web.asked[-4:])
teacher.close()
teacher = connect()
check("and Guppy still says so", teacher.becomes("webfilter", True), teacher.state)
webfilter(True, settings={"mode": "allow", "categories": [], "block": [], "allow": [FREE]})
check("only allowed ones", in_force(lambda: not arrives(BLOCKED, 4)) and arrives(FREE), Web.asked[-4:])
webfilter(False)
check("afterwards every website opens", in_force(lambda: arrives(BLOCKED, 5)) and arrives(FREE), said())


def restrictions():
    """What Android keeps for Brave."""
    text = shell(f"cat /data/system/users/0/res_{BRAVE}.xml; cmd device_policy list-policies 2>/dev/null; dumpsys device_policy")
    return {name for name in (*brave["settings"], "URLAllowlist") if name in text}


kept = restrictions()
check("and only the settings of the school are left", "BraveWalletDisabled" in kept and "URLAllowlist" not in kept, kept)

say("A restart")
webfilter(True, settings=FILTER)
boot = boot_count()
subprocess.run(["adb", "reboot"], check=False, timeout=60)
time.sleep(15)
adb("wait-for-device")
until(lambda: boot_count() > boot, 240)
reconnect(boot + 1)
check("the reset ran", until(reset_done, 240), state())
visit(FREE, "/")
until(lambda: on_top(BRAVE), 60)
pages = welcome()
check("Brave is empty again: it greets again", pages, said())
bookmarks(BRAVE)
check("the filter has ended", arrives(BLOCKED, 90), said())
kept = restrictions()
check("the settings of the school have not", "BraveWalletDisabled" in kept and "URLAllowlist" not in kept, kept)
crash = shell("logcat -d -b crash -v brief")
check("nothing has crashed", "wi_wissen" not in crash and BRAVE not in crash, crash[-800:])
end()
