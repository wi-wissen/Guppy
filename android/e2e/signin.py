#!/usr/bin/env python3
"""Trial: the password of a website, many times."""
import base64, os, time
from tablet import APP, Node, check, end, find, on_top, reset_done, said, set_up, shell, shot, state, until
import webpages
from webpages import OWN, bridge, fresh_start, open_start, seen, sees, signed_in, tap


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
bad = 0
for n in range(30):
    shell(f"am broadcast -n {APP}/.E2eWebReceiver --ez close true"); time.sleep(1); shell(f"kill -9 $(pidof {APP}:web)"); time.sleep(1)
    fresh_start(); signed_in.clear(); shell("logcat -c"); tap("Secret")
    asked = sees("10.0.2.2 asks for a username and a password.", seconds=15)
    write("mia"); a = said()
    shell("input keyevent KEYCODE_ENTER"); write("geheim", "\u2022" * 6); b = said()
    shell("input keyevent KEYCODE_ENTER"); time.sleep(0.5); c = said()
    good = sees("Secret page", seconds=10); bad += not good
    got = [it and base64.b64decode(it.split()[1]).decode(errors="replace") if it else None for it in signed_in]
    print("TURN", n, "asked", bool(asked), "GOOD" if good else "BAD", "server got", got, flush=True)
    if not good:
        print("   after name", a, "\n   after password", b, "\n   after enter", c, "\n   now", said(), flush=True)
        print(shell("logcat -d | grep -iE 'Guppy|chromium|LatinIme|autofill|FATAL|ANR' | tail -15"), flush=True)
        if find("Cancel"): tap("Cancel")
print("TURNS bad:", bad, "of 30"); end()
