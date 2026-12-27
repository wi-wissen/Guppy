#!/usr/bin/env python3
"""Trial, not for main: the reset at midnight in deep idle, and what is seen when the tablet falls asleep in the middle of it."""
import http.server
import os
import re
import threading
import time

from tablet import APP, Picture, check, end, hook, on_top, reset_done, say, set_up, shell, shot, state, until

VICTIM = "com.android.chrome"
TRACE = f"/data/data/{VICTIM}/files/day-marker"
STATE = f"/data/user_de/0/{APP}/shared_prefs/state.xml"


def now():
    return int(shell("date +%s"))


def midnight():
    hours, minutes, seconds = map(int, shell("date +%H:%M:%S").split(":"))
    return now() + 86400 - hours * 3600 - minutes * 60 - seconds


def is_on():
    return "mWakefulness=Awake" in shell("dumpsys power | grep mWakefulness=")


def is_left():
    return "yes" in shell(f"test -e {TRACE} && echo yes")


class Web(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/html")
        self.end_headers()
        self.wfile.write(b"<body bgcolor=red><h1>of the day before</h1>")

    def log_message(self, *_):
        pass


web = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Web)
threading.Thread(target=web.serve_forever, daemon=True).start()


def alike(a, b):
    """How much of two pictures is the same."""
    spots = [(x / 24, y / 24) for x in range(1, 24) for y in range(1, 24)]
    return round(sum(a.at(x * a.width, y * a.height) == b.at(x * b.width, y * b.height) for x, y in spots) / len(spots), 2)


def use():
    shell(f"echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent {VICTIM}")
    home = Picture()
    shell(f"am start -a android.intent.action.VIEW -d http://10.0.2.2:{web.server_port}/ {VICTIM}")
    if not check("an app is in use", until(lambda: on_top(VICTIM), 60), shell("dumpsys activity activities | grep ResumedActivity")):
        end()
    time.sleep(8)
    app = Picture()
    print("      middle and quarters:", [app.at(app.width * x, app.height * y) for x, y in ((.5, .5), (.25, .25), (.75, .75))], "as the start screen:", alike(app, home))
    check("and looks different from the start screen", alike(app, home) < .5)
    shell(f"mkdir -p /data/data/{VICTIM}/files; echo secret > {TRACE}")
    return app


def evening():
    """The screen off and deep idle, 25 s before midnight."""
    shell(f"cmd alarm set-time {midnight() - 25}000; input keyevent SLEEP")
    until(lambda: not is_on(), 10)
    until(lambda: shell("dumpsys deviceidle step deep; dumpsys deviceidle get deep").strip().endswith("IDLE"), 10)
    print("      idle " + shell("dumpsys deviceidle get light; dumpsys deviceidle get deep; date").replace("\n", " "))


set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
shell("settings put global auto_time 0; dumpsys battery unplug; settings put system screen_off_timeout 1800000")

say("Midnight in deep idle")
use()
evening()
seen = set()
stop = time.monotonic() + 90
while time.monotonic() < stop and is_left():
    for line in shell("dumpsys power | grep 'guppy:'; dumpsys deviceidle get deep").splitlines():
        seen.add(re.sub(r"ACQ=\S+", "", line.strip())[:140])
print("RESULT locks and idle while it runs:", seen)
check("emptied", until(lambda: not is_left() and reset_done(), 60), (state(), shell("date; dumpsys deviceidle get deep")))
print("RESULT " + shell("date").strip(), "report", state().get("reset_failures"), "screen on:", is_on())

for pause in ("0", "0.4", "1.2"):
    say(f"Asleep {pause} s after the reset has begun")
    shell("input keyevent WAKEUP")
    time.sleep(8)
    shell("input keyevent HOME")
    time.sleep(2)
    before = use()
    evening()
    pid = shell(f"pidof {APP}").strip()
    # As if the processor stopped: the app does not go on until somebody takes the tablet.
    print("      " + shell(f"n=0; while ! grep -q 'last_reset_boot\" value=\"-1\"' {STATE}; do n=$((n+1)); [ $n -gt 3000 ] && break; sleep 0.02; done; sleep {pause}; kill -STOP {pid}; echo stopped after $n; date").replace("\n", " "))
    time.sleep(15)
    print("RESULT the trace while it sleeps:", is_left())
    shell(f"kill -CONT {pid}; input keyevent WAKEUP")
    begin = time.monotonic()
    pictures = []
    for at in range(5):
        pictures.append(Picture())
        shot(f"taken-{pause}-{at}")
    same = [alike(p, before) for p in pictures]
    done = until(lambda: not is_left() and reset_done(), 90)
    print(f"RESULT {pause}: like the app of the day before, after waking {same}; finished {done} after {time.monotonic() - begin:.1f} s; {state().get('reset_failures')}")
end()
