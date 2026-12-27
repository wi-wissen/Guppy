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
for number in range(8):
    subprocess.Popen(["adb", "shell", f"su 2000,2000,3003 sh /data/local/tmp/probe-loop.sh {number}"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def connect():
    end = time.monotonic() + 60
    while time.monotonic() < end:
        one = Watched()
        if until(lambda: one.state, 5):
            return one
        one.process.kill()
        adb("forward", "tcp:47100", "tcp:47100")
        time.sleep(0.5)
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
late, times, refused = [], [], 0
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
        print(f"block round {number}: {len(found)} requests after \"blocked\", {found[:12]} ms")
    count = len(hits)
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

for number in range(5):
    control.send(cmd="internet", on=True)
    control.becomes("internet", True, 15)
    time.sleep(2)
    start, seen = time.monotonic(), len(states)
    shell(f"kill -9 $(pidof {APP})")
    until(lambda: control.ended, 10)
    back = connect()
    connected = time.monotonic()
    states.append((connected, back.state.get("internet")))
    time.sleep(15)
    end = time.monotonic()
    every = leaks(start, end)
    print(f"block KILL {number}: {len(every)} requests, first {every[:1]}, last {every[-1:]} ms; connected again after {round((connected - start) * 1000)} ms "
          f"with internet={back.state.get('internet')}; requests while \"blocked\": {len([x for x in every if x > (connected - start) * 1000 and back.state.get('internet')])}, "
          f"states {[(round((t - start) * 1000), on) for t, on in states[seen:]]}", flush=True)
    vpn = shell("dumpsys connectivity | grep -c 'type: VPN\\|ransports: VPN\\|VPN CONNECTED'").strip()
    print(f"      VPN lines {vpn}; " + shell("logcat -d -v time -s Guppy:W | tail -3").replace("\n", " | ")[:400], flush=True)
    control = back
    control.send(cmd="internet", on=False)
    control.becomes("internet", False, 15)
    until(lambda c=len(hits): len(hits) > c + 5, 20)
shell("touch /data/local/tmp/stop")
os._exit(0)
