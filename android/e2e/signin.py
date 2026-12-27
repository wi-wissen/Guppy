#!/usr/bin/env python3
"""Trial: the password of a website, many times."""
import base64, os, time
import tablet
from tablet import APP, adb, Node, check, end, find, on_top, reset_done, said, set_up, shell, shot, state, until
import webpages
from webpages import OWN, WINDOW, arrives, asked, forget, bridge, fresh_start, open_start, seen, sees, signed_in, tap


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


set_up({"device.json": {"room": "e2e", "number": "09"}, "admin.json": {"password": "e2e-password"},
        "desktop.json": {"bookmarks": [{"title": "Schule", "url": f"{OWN}/start"}]}}, os.environ["GUPPY_APK"])
shell("settings put secure stylus_handwriting_enabled 0")
check("ready", until(reset_done, 180), state()); bridge(); time.sleep(3)
from webpages import turn
API = 36
fresh_start(); tap("Download"); time.sleep(5)
bad = {}
began = time.monotonic()
for n in range(48):
    if time.monotonic() - began > 19 * 60: break
    turn[0] = n
    before = n % 2 == 0
    shell(f"settings put global guppy_before {int(before)}")
    way = ("keyboard as new", "keyboard ended")[n // 2 % 2] + (", field BEFORE" if before else ", field NOW")
    ime = shell("settings get secure default_input_method").strip().split("/")[0]
    if "as new" in way: shell(f"pm clear {ime}")
    if "Google" in way: shell("pm clear com.google.android.gms")
    if "ended" in way: shell(f"am force-stop {ime}")
    if n < 3: print("   ime", ime, shell("settings get secure default_input_method").strip(), flush=True)
    time.sleep(2)
    fresh_start(); signed_in.clear(); shell("logcat -c"); tap("Secret")
    came = sees("10.0.2.2 asks for a username and a password.", seconds=15)
    if n < 2: print("   inputType", shell("dumpsys input_method | grep -m3 -iE 'inputType=|privateImeOptions'"), flush=True)
    write("mia"); one = said()
    pass
    shell("input keyevent KEYCODE_ENTER"); time.sleep(1); named = "mia" if find("mia") else [w for w in said() if w.lower().startswith("mia")]; write("geheim", "\u2022" * 6); two = said()
    pass
    shell("input keyevent KEYCODE_ENTER")
    good = sees("Secret page", seconds=12); bad.setdefault(way, []).append(int(not good))
    got = [it and base64.b64decode(it.split()[1]).decode(errors="replace") if it else None for it in signed_in]
    print("TURN", n, way, "asked", bool(came), "GOOD" if good else "BAD", "after enter", named, "server got", got, flush=True)
    if not good:
        print("   after name", one, "after password", two, "now", said(), flush=True)
        print(shell("logcat -d | grep -iE 'Guppy|chromium|LatinIme|autofill|FATAL|ANR|KEYCODE' | tail -20"), flush=True)
        if find("Cancel"): tap("Cancel")
print("TURNS bad:", bad); end()
