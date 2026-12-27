#!/usr/bin/env python3
"""A pupil tablet: what is gone after a reset, and what the teacher can do that classroom.py does not try.

    GUPPY_APK      the test build
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator with Chrome. The teacher is OpenSSH.
"""
import http.server
import os
import re
import struct
import subprocess
import tempfile
import threading
import time

from tablet import (APP, Picture, Teacher, adb, boot_count, check, close, end, hook, on_top, reconnect, reset_done, say, school_key, set_up,
                    shell, shot, state, until)

CHROME = "com.android.chrome"
SECRET = "geheime-seite"
ORANGE = (245, 130, 31)
key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()
FILES = {
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password"},
    "network.json": {"wifi": {"ssid": "AndroidWifi", "password": ""}},
    "classroom.json": {"private_key": private},
}


class Web(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/html")
        self.send_header("Set-Cookie", f"{SECRET}=1; Max-Age=99999")
        self.end_headers()
        self.wfile.write(f"<title>{SECRET}</title><h1>the website</h1>".encode())

    def log_message(self, *_):
        pass


def connect():
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(8):
        found = Teacher(key, "e2e-01")
        if until(lambda: found.state, 8):
            return found
        found.close()
    return found


def in_browser():
    """How many files of Chrome know the page."""
    return int(shell(f"grep -rl {SECRET} /data/data/{CHROME} 2>/dev/null | wc -l").strip().replace("adb: device offline", "") or 0)


def wallpaper():
    """The picture as Android stores it; nothing while it is the one of the system."""
    return shell("md5sum /data/system/users/0/wallpaper_orig 2>/dev/null").split(" ")[0]


def loudness(command):
    return shell(f"cmd media_session volume --stream 3 {command} 2>&1 || media volume --stream 3 {command}")


def volume():
    # Android 11 does not answer the question of the shell.
    found = re.search(r"volume is (\d+)", loudness("--get")) or re.search(r"STREAM_MUSIC:(?:\n(?!- ).*)*?streamVolume:\s*(\d+)", shell("dumpsys audio"))
    return int(found.group(1)) if found else None


def networks():
    return sorted({line.split()[1] for line in shell("cmd wifi list-networks").splitlines()[1:] if len(line.split()) > 1 and line.split()[0].isdigit()})


set_up(FILES, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
check("every step of it worked", state().get("reset_failures") == [], state().get("reset_failures"))
check("the Wi-Fi of the school is stored", until(lambda: networks() == ["AndroidWifi"], 20), shell("cmd wifi list-networks; cmd wifi status"))

bad = 0
OUT = os.environ["GUPPY_OUT"]
log = open(f"{OUT}/logcat-all.txt", "ab")
subprocess.Popen(f"while true; do adb logcat -b all -v threadtime; echo '=== log starts again'; sleep 1; done", shell=True, stdout=log, stderr=log)


def system_server():
    return shell("pidof system_server").strip(), shell("cat /proc/sys/kernel/random/boot_id").strip()


print("      first", system_server(), flush=True)
for turn in range(1, 61):
    now = time.strftime("%H:%M:%S")
    print(f"      round {turn} {now} {system_server()} boot {boot_count()}", flush=True)
    say("What a pupil leaves")
    before = wallpaper(), volume(), networks()
    print(f"      {before}")
    web = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Web)
    threading.Thread(target=web.serve_forever, daemon=True).start()
    shell(f"echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent {CHROME}")
    shell(f"am start -a android.intent.action.VIEW -d http://10.0.2.2:{web.server_port}/{SECRET} {CHROME}")
    time.sleep(5)
    shell("input keyevent HOME")  # then Chrome writes everything down
    check("Chrome remembers a page", until(lambda: in_browser() > 0, 60))
    hook("wallpaper")
    check("another wallpaper", until(lambda: wallpaper() not in ("", before[0])), wallpaper())
    loudness("--set 15")
    check("louder", volume() == 15, loudness("--get") + shell("dumpsys audio | grep -A8 STREAM_MUSIC | head -20"))
    shell("cmd wifi add-network Hotspot open")
    check("a network of their own", "Hotspot" in networks(), networks())
    # Nobody but the app may switch the Wi-Fi of a pupil tablet from Android 13 on, so this needs an admin.
    hook("admin")
    shell("svc wifi disable")
    check("the Wi-Fi is off", until(lambda: "Wifi is disabled" in shell("cmd wifi status"), 15), shell("cmd wifi status")[:300])
    last = state().get("reset_time")
    hook("reset")
    check("the reset ran", until(lambda: state().get("reset_time") != last and reset_done(), 180), state())
    check("the history of the browser is gone", in_browser() == 0, shell(f"grep -rl {SECRET} /data/data/{CHROME}"))
    check("the wallpaper is the one from before", wallpaper() == before[0], (wallpaper(), before))
    check("the volume too", volume() == before[1], (volume(), before))
    check("only the Wi-Fi of the school is left", networks() == ["AndroidWifi"], networks())
    check("and it is on", until(lambda: "Wifi is enabled" in shell("cmd wifi status"), 10), shell("cmd wifi status")[:300])
    check("and connected", until(lambda: "AndroidWifi" in shell("cmd wifi status"), 60), shell("cmd wifi status")[:300])

    say("Signs")
    teacher = connect()
    if not check("the teacher is connected", teacher.state):
        end()
    shell(f"am start -n {CHROME}/com.google.android.apps.chrome.Main")
    check("the pupil works in an app", until(lambda: on_top(CHROME)))
    teacher.send(cmd="pictures", on=True)
    check("the pupil is watched", teacher.becomes("picture", "ok", 40), teacher.state)
    time.sleep(2)
    if not check(f"round {turn}: stays in the app", on_top(CHROME), shell("dumpsys activity activities | grep ResumedActivity")):
        print(shell("logcat -d -v time | grep -E 'Guppy|ActivityTaskManager|ActivityManager|MediaProjection|WindowManager|fp2|chromium|AndroidRuntime|DEBUG|lowmemory' | tail -170"))
        print(shell("logcat -d -b events -v time | grep -E 'wm_|am_' | tail -170"), flush=True)
        bad += 1
        if bad == 2:
            end()
    teacher.close()
    web.shutdown()
    web.server_close()
    shell("input keyevent HOME")
    time.sleep(6)
end()
