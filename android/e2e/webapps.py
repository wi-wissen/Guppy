#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Websites in windows of their own, on an emulator.

    GUPPY_APK=… webapps.py        (on a fresh emulator)

The websites are pages of this computer. The emulator sees it as 10.0.2.2, the school's website. The names below
"localhost" lead here too, through adb: WebView resolves all of them to the tablet itself. What counts is what arrives
at the server: a page that was refused is never asked for.
"""
import os
import time

import tablet
import webpages
from tablet import APP, Picture, adb, check, close, end, find, hook, on_top, reset_done, said, say, set_up, shell, shot, state, until
from webpages import COLOR, MARK, OWN, WINDOW, arrives, asked, block, bridge, forget, fresh_start, left_over, open_start, pid, pull, refused, seen, sees, tap

API = int(os.environ["GUPPY_API"])

say("Setup")
set_up({
    "device.json": {"room": "e2e", "number": "09"},
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
    "desktop.json": {"bookmarks": [{"title": "Schule", "url": f"{OWN}/start"}, {"title": "Online", "url": "http://example.com/"},
                                   {"title": "Im Browser", "url": f"{OWN}/browser"}]},
    "android.json": {"web_apps": [{"url": f"{OWN}/start", "hosts": ["login.localhost"]}, {"url": f"{OWN}/browser", "open": "browser"},
                                  {"url": f"{OWN}/extra", "name": "Nur Tablet"}],
                     # Without an arrangement by the school they are only among all apps.
                     "home": {"dock": ["com.android.chrome"], "pages": [[f"{OWN}/start", "http://example.com/", f"{OWN}/browser", f"{OWN}/extra"]]}},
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
if not check("and shown", sees("Inside", seconds=30), str(webpages.looked)):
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
