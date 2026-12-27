#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""A single website is all a tablet allows, as in an exam, and no way leads to a browser.

    GUPPY_APK=… web_kiosk.py        (on a fresh emulator)

The website is one of those that otherwise open in the browser: in the kiosk it gets a window all the same. Android's log
says which app came to the front, so a browser that was there for a moment only is found too.
"""
import os
import re
import time

import tablet
from tablet import APP, adb, check, end, on_top, reset_done, said, say, set_up, shell, shot, state, until
from webpages import FOREIGN, OWN, WINDOW, arrives, asked, bridge, forget, in_page, more, page, sees, tap

API = int(os.environ["GUPPY_API"])
WAYS = {
    "Foreign link": f"{FOREIGN}/link",
    "Named browser": "intent://example.org/#Intent;scheme=https;package=com.android.chrome;end",
    "Any browser": "intent:https://example.org/#Intent;action=android.intent.action.VIEW;end",
    "Chrome address": "googlechrome://navigate?url=https://example.org/",
    "Store": "market://details?id=org.mozilla.firefox",
    "Mail": "mailto:somebody@example.org",
    "Settings": "intent:#Intent;action=android.settings.SETTINGS;end",
}
more["/ways"] = page("Ways", "".join(f'<a href="{url}">{name}</a> ' for name, url in WAYS.items()) + f"""
<a href={FOREIGN}/blank target=_blank>New window</a> <button onclick="window.open('{FOREIGN}/opened')">Opened</button>
<a href=/made.html>Download</a> <a href=/files>Files</a><p style="font-size:40px">Selectable</p>""")


def to_front():
    """The apps that came to the front since the log was emptied."""
    log = shell("logcat -b events -d | grep -E 'wm_(set_)?resumed?_activity|wm_on_resume_called'")
    return set(re.findall(r"([a-z][\w.]+)/", log)) | {it for it in BROWSERS if it in log}


def never_a_browser(name):
    found = BROWSERS & to_front()
    return check(f"{name}: no browser came to the front", not found, found)


def text_menu():
    """What can be done with selected text. The menu is a window of its own beside the page."""
    for windows in ("--windows", ""):
        dump = shell(f"rm -f /sdcard/ui.xml; uiautomator dump {windows} /sdcard/ui.xml 2>&1; cat /sdcard/ui.xml; rm -f /sdcard/ui.xml")
        words = set(re.findall(r'(?:text|content-desc)="([^"]+)"', dump))
        if words & {"Copy", "Select all", "Share"}:
            return words
    return None


def begin():
    """The window anew, on its first page."""
    shell(f"am broadcast -n {APP}/.E2eWebReceiver --ez close true")
    shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    forget()
    tap("Test")
    return until(lambda: on_top(WINDOW), 15) and arrives("/ways", seconds=15) and sees("Foreign link", seconds=15)


say("Before the setup")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
BROWSERS = set(re.findall(r"^\s*([\w.]+)/", shell("cmd package query-activities --brief -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.org"), re.M))
check("the tablet has a browser", BROWSERS, "nothing below would prove anything")
shell("logcat -b events -c; am start -a android.intent.action.VIEW -d https://example.org")
check("which the log names when it comes to the front", until(lambda: BROWSERS & to_front(), 30), shell("logcat -b events -d | grep wm_ | tail -5"))
shell("input keyevent KEYCODE_HOME")
set_up({
    "device.json": {"room": "e2e", "number": "10"},
    "admin.json": {"password": "e2e-password"},
    "desktop.json": {"bookmarks": [{"title": "Test", "url": f"{OWN}/ways"}, {"title": "Another", "url": f"{OWN}/another"}]},
    "android.json": {"web_apps": [{"url": f"{OWN}/ways", "open": "browser"}], "kiosk": {"enabled": True, "web_apps": [f"{OWN}/ways"]}},
}, os.environ["GUPPY_APK"])
check("the first reset is done", until(reset_done, 120), state())
check("the kiosk is on", until(lambda: state().get("lock_task") == 1, 20), state())
bridge()
shell("logcat -b events -c")

say("The website")
shell("input keyevent KEYCODE_HOME")
time.sleep(2)
names = said()
check("only it is on the start screen", "Test" in names and "Another" not in names and "Chrome" not in names, names)
check("it opens in its own window, although it belongs to the browser", begin(), said())
shot("web-kiosk")
never_a_browser("opening")

say("Links")
for name in [*WAYS, "New window", "Opened"]:
    begin()
    shell("logcat -b events -c")
    tap(name)
    time.sleep(3)
    check(f"{name}: the page stays", on_top(WINDOW), shell("dumpsys activity activities | grep ResumedActivity"))
    check(f"{name}: the foreign website is never asked", not [it for it in asked if "foreign" in it[0]], asked)
    never_a_browser(name)

say("Files and text")
begin()
shell("logcat -b events -c")
tap("Download")
check("a page is saved", until(lambda: "made" in shell("ls /sdcard/Download"), 15), shell("ls /sdcard/Download"))
words = said()
check("but not offered to open: only the browser could", "Open" not in words, words)
begin()
place = in_page("Selectable")
if check("there is text to select", place, said()):
    shell(f"input swipe {place[0]} {place[1]} {place[0]} {place[1]} 1500")
    time.sleep(2)
    until(text_menu, 15)
    menu = text_menu() or set()
    shot("web-kiosk-text")
    check("it can be copied", "Copy" in menu, menu or "no menu was read")
    check("but not shared or searched for", menu and not menu & {"Share", "Web search", "Translate", "Assist"}, menu)
    shell("input keyevent KEYCODE_BACK")
never_a_browser("text")
begin()
tap("Files")
if check("the page for files opens", arrives("/files"), asked):
    until(lambda: tablet.find("Choose", "No file chosen"), 15)
    shell("logcat -b events -c")
    tap("Choose" if tablet.find("Choose") else "No file chosen")
    check("the file dialog opens", until(lambda: on_top("documentsui"), 15), said())
    offered = said()
    check("it offers no other app", not {"Share", "Open with", "Chrome"} & set(offered), offered)
    shell("input keyevent KEYCODE_HOME")
    check("home leads to the start screen", until(lambda: on_top("HomeActivity"), 10), shell("dumpsys activity activities | grep ResumedActivity"))
    never_a_browser("file dialog")
    # The file app is suspended while files are closed. Only the owner of the tablet may do that.
    begin()
    tap("Files")
    arrives("/files")
    until(lambda: tablet.find("Choose", "No file chosen"), 15)
    choose = "Choose" if tablet.find("Choose") else "No file chosen"
    file_app = next(it for it in ("com.google.android.documentsui", "com.android.documentsui") if "package:" in shell(f"pm path {it}"))
    suspend = f"am broadcast -n {APP}/.E2eWebReceiver --es suspend {file_app} --ez on "
    answer = shell(suspend + "true")
    if check("the file app can be suspended", "done" in answer, answer):
        tap(choose)
        check("then the page stays and a note says it", until(lambda: "Files are closed at the moment." in said(), 4) and on_top(WINDOW), said())
        begin()
        shell("rm -f /sdcard/Download/*")
        tap("Download")
        check("nor can anything be saved", until(lambda: "Files are closed at the moment." in said(), 4) and not shell("ls /sdcard/Download").strip(), said())
        shell(suspend + "false")
        begin()
        tap("Files")
        arrives("/files")
        until(lambda: tablet.find(choose), 15)
        time.sleep(4)
        tap(choose)
        check("and the page can ask again", until(lambda: on_top("documentsui"), 15), said())

say("Closed and crashed")
begin()
shell("input keyevent KEYCODE_BACK")
check("back at the first page leads to the start screen", until(lambda: on_top("HomeActivity"), 10), shell("dumpsys activity activities | grep ResumedActivity"))
begin()
shell(f"kill -9 $(pidof {APP}:web)")
time.sleep(4)
check("a crash of the window leads to nothing else", on_top(APP), shell("dumpsys activity activities | grep ResumedActivity"))
check("and it opens again", begin(), said())

say("Past the window")
starts = ["am start -a android.intent.action.VIEW -d https://example.org", "am start -a android.intent.action.VIEW -f 0x10008000 -d https://example.org",
          "am start -a android.intent.action.WEB_SEARCH --es query guppy", "am start -a android.intent.action.MAIN -c android.intent.category.APP_BROWSER"]
starts += [f"monkey -p {name} -c android.intent.category.LAUNCHER 1" for name in BROWSERS]
# A keyboard has keys for the browser, for the search and for the last apps.
starts += ["input keyevent KEYCODE_EXPLORER", "input keyevent KEYCODE_SEARCH", "input keyevent KEYCODE_ASSIST", "input keyevent KEYCODE_APP_SWITCH"]
if API >= 33:
    starts += ["input keycombination KEYCODE_META_LEFT KEYCODE_B", "input keycombination KEYCODE_ALT_LEFT KEYCODE_TAB"]
for command in starts:
    begin()
    shell("logcat -b events -c")
    shell(command)
    time.sleep(3)
    check(f"{command}: still here", on_top(APP), shell("dumpsys activity activities | grep ResumedActivity"))
    never_a_browser(command)

say("The end")
check("a teacher's kiosk with a website the school does not have is refused", "refused" in shell(
    f"am broadcast -n {APP}/.E2eWebReceiver --es kiosk {OWN}/unknown"))
check("the kiosk is still on", state().get("lock_task") == 1, state())
end()
