#!/usr/bin/env python3
"""Measures the internet block: block.py KEY DEVICE ROUNDS   (after the setup of run.sh, for the trial branch only)

Eight loops on the tablet ask a public address without a pause, as an ordinary user. The server on this computer
writes down when a request arrives, and the connection to the tablet when it says that the internet is blocked.
A request that arrives while the tablet says "blocked" is a leak.
"""
import http.server
import os
import pathlib
import subprocess
import sys
import threading
import time

ROUNDS = int(sys.argv[3])
sys.argv.append("none")
exec(pathlib.Path(__file__).with_name("classroom.py").read_text().split("control = Control()\n")[0].replace("KEY, DEVICE, TEST_APP = sys.argv[1:4]", "KEY, DEVICE = sys.argv[1:3]; TEST_APP = ''"))

hits, states = [], []           # (time, when the tablet sent it), (time, internet)


class Server(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        hits.append((time.monotonic(), self.path))
        self.send_response(200)
        self.end_headers()

    def log_message(self, *_):
        pass


class Watched(Control):
    def __setattr__(self, name, value):
        if name == "state" and value and (not states or states[-1][1] != value.get("internet")):
            states.append((time.monotonic(), value.get("internet")))
        object.__setattr__(self, name, value)


http.server.ThreadingHTTPServer.request_queue_size = 128
server = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Server)
threading.Thread(target=server.serve_forever, daemon=True).start()
PORT = server.server_port
subprocess.run(["sudo", "-n", "ip", "address", "replace", "198.51.100.7/32", "dev", "lo"], check=True)
loop = ("i=0; while [ ! -e /data/local/tmp/stop ]; do i=$((i+1)); printf \"GET /%s-$i HTTP/1.0\\r\\n\\r\\n\" $0 | "
        f"timeout 2 nc -w 1 198.51.100.7 {PORT} >/dev/null 2>&1; done")
shell("rm -f /data/local/tmp/stop")
with open("/tmp/probe-loop.sh", "w") as f:
    f.write(loop + "\n")
adb("push", "/tmp/probe-loop.sh", "/data/local/tmp/probe-loop.sh")
loops = {}


def keep_asking():
    """Starts the loops, and again the ones that have ended."""
    ended = [number for number in range(8) if number not in loops or loops[number].poll() is not None]
    for number in ended:
        loops[number] = subprocess.Popen(["adb", "shell", f"su 2000,2000,3003 sh /data/local/tmp/probe-loop.sh {number}"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return len(ended)


keep_asking()


def connect():
    end = time.monotonic() + 60
    while time.monotonic() < end:
        one = Watched()
        wait = time.monotonic() + 5
        while time.monotonic() < wait and not one.state and one.process.poll() is None:
            time.sleep(0.02)
        if one.state:
            return one
        one.process.kill()
        adb("forward", "tcp:47100", "tcp:47100")
        time.sleep(0.1)
    raise SystemExit("no connection")


def leaks(since, to):
    return [round((at - since) * 1000) for at, _ in hits if since < at < to]


def between(since, to):
    """Hits while the newest state said "blocked", in ms after `since`."""
    found = []
    for at, _ in list(hits):
        if since < at < to:
            before = [on for when, on in states if when <= at]
            if before and before[-1]:
                found.append(round((at - since) * 1000))
    return found


control = connect()
print(f"block loops reach the address: {until(lambda: len(hits) > 20, 30)}", flush=True)
late, times, refused, lifted = [], [], 0, time.monotonic()
for number in range(ROUNDS):
    asked = time.monotonic()
    control.send(cmd="internet", on=True)
    if not control.becomes("internet", True, 15):
        refused += 1
        print(f"block round {number}: never blocked, {control.state.get('internet')}")
        continue
    said = states[-1][0]
    times.append(round((said - asked) * 1000))
    time.sleep(1.5)
    found = leaks(said, time.monotonic())
    late.append(max(found, default=0))
    if found:
        print(f"block round {number}: {len(found)} requests after \"blocked\", {found[:12]} … {found[-1]} ms; blocked after {times[-1]} ms, "
              f"unblocked {round((asked - lifted) * 1000)} ms before")
        if found[-1] > 150:
            for line in shell("logcat -d -v time -t 400 | grep -iE 'vpn|ConnectivityService|InternetBlock|netd|Guppy' | tail -45").splitlines():
                print("block log " + line[:230])
    count, lifted = len(hits), time.monotonic()
    control.send(cmd="internet", on=False)
    control.becomes("internet", False, 15)
    until(lambda: len(hits) > count + 5, 15)
print(f"block RESULT rounds={ROUNDS} refused={refused} with_leak={sum(1 for x in late if x)} latest_leak_ms={max(late, default=0)} "
      f"time_until_blocked_ms={sorted(times)[len(times) // 2] if times else None} max={max(times, default=0)}", flush=True)

for number in range(5):
    control.send(cmd="internet", on=True)
    control.becomes("internet", True, 15)
    time.sleep(2)
    start = time.monotonic()
    shell("svc wifi disable")
    time.sleep(4)
    shell("svc wifi enable")
    time.sleep(10)
    print(f"block WIFI {number}: requests while \"blocked\": {between(start, time.monotonic())[:12]}, state {control.state.get('internet')}, "
          f"connection {'ended' if control.ended else 'alive'}", flush=True)
    if control.ended:
        control = connect()
    control.send(cmd="internet", on=False)
    control.becomes("internet", False, 15)
    until(lambda c=len(hits): len(hits) > c + 5, 20)

# Otherwise the app closes USB debugging at its next start, and the loops end with the connection.
print("block usb: " + shell(f"am broadcast -n {APP}/.E2eReceiver --es do open_usb").replace("\n", " ")[-120:])
for number in range(12):
    # First the app, then the process of the block itself.
    victim = APP if number < 6 else APP + ":block"
    print(f"block KILL {number} {victim[len(APP):] or 'app'}: {keep_asking()} loops started again", flush=True)
    if not until(lambda c=len(hits): len(hits) > c + 20, 30):
        print("block KILL: the loops do not reach the address, not measured")
        continue
    control.send(cmd="internet", on=True)
    blocked = control.becomes("internet", True, 15)
    time.sleep(2)
    quiet = len(hits)
    time.sleep(1)
    before, start = shell(f"pidof {victim}").strip(), time.monotonic()
    quiet = len(hits) - quiet
    seen = len(states) - 1      # "blocked", which counts until the tablet says something else
    shell(f"kill -9 {before}")
    if victim == APP:
        control.process.kill()
        states.append((time.monotonic(), "connection ended"))
        seen = len(states)
        control = connect()
    time.sleep(25)
    every, told = leaks(start, time.monotonic()), [(round((t - start) * 1000), on) for t, on in states[seen:]]
    wrong = []
    for at in every:
        so_far = [on for when, on in told if when <= at]
        if so_far and so_far[-1] is True:
            wrong.append(at)
    print(f"block KILL {number}: blocked {blocked}, {quiet} requests just before, process {before} -> {shell(f'pidof {victim}').strip()}; "
          f"open: {len(every)} requests from {every[:1]} to {every[-1:]} ms; the tablet said {told}; {len(wrong)} requests while it said blocked, last {wrong[-1:]} ms", flush=True)
    control.send(cmd="internet", on=False)
    control.becomes("internet", False, 15)
shell("touch /data/local/tmp/stop")
os._exit(0)
