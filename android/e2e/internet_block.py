#!/usr/bin/env python3
"""How tight is the internet block of the classroom?

    internet_block.py KEY DEVICE ROUNDS     (called by run.sh with GUPPY_ONLY=internet-block)

Eight loops on the tablet ask an address outside every private network without a pause, as an ordinary user. It leads
to this computer, which writes down when a request arrives, beside the time at which the tablet says "blocked". A
request that arrives while the tablet says so is a leak: a single check after a moment would not see it.

Prints "ok", "FAIL" and "note" lines as run.sh does, and ends with 1 after a failure. Needs only the
standard library, and "sudo ip".
"""
import http.server
import json
import os
import subprocess
import sys
import tempfile
import threading
import time

KEY, DEVICE, ROUNDS = sys.argv[1], sys.argv[2], int(sys.argv[3])
APP = "io.github.wi_wissen.goldfish"
OUTSIDE = "198.51.100.7"        # reserved for documentation; the app's own probe uses 198.51.100.1
BACK_MS = 10_000                # after its own process has died, the block must be back by then
ADMIT_MS = 3_000                # and the tablet must say by then that nothing is blocked

hits = []                       # when a request arrived
failed = []                     # names of the checks that did not hold
states = []                     # (when, what the tablet said about the internet block)


def check(name, good, detail=""):
    if not good:
        failed.append(name)
    print(f"ok    {name}" if good else f"FAIL  {name}" + (f"\n      {str(detail)[:900]}" if detail else ""), flush=True)


def note(text):
    print(f"note  {text}", flush=True)


def adb(*args):
    return subprocess.run(["adb", *args], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60).stdout.decode(errors="replace").replace("\r", "")


def shell(command):
    return adb("shell", command)


def until(condition, seconds):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if condition():
            return True
        time.sleep(0.05)
    return False


class Server(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        hits.append(time.monotonic())
        self.send_response(200)
        self.end_headers()

    def log_message(self, *_):
        pass


http.server.ThreadingHTTPServer.request_queue_size = 128
server = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Server)
threading.Thread(target=server.serve_forever, daemon=True).start()
subprocess.run(["sudo", "-n", "ip", "address", "replace", OUTSIDE + "/32", "dev", "lo"], check=True)

known = tempfile.NamedTemporaryFile("w", suffix=".known_hosts", delete=False)
known.write("@cert-authority * " + open(KEY + ".pub").read())
known.close()


class Teacher:
    """The connection for commands, as Goldfish OS opens it."""

    def __init__(self):
        self.internet = None
        self.process = subprocess.Popen(
            ["ssh", "-T", "-p", "47100", "-i", KEY, "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes",
             "-o", f"HostKeyAlias={DEVICE}", "-o", f"UserKnownHostsFile={known.name}", "-o", "GlobalKnownHostsFile=/dev/null",
             "-o", "StrictHostKeyChecking=yes", "-o", "HostKeyAlgorithms=ssh-ed25519-cert-v01@openssh.com",
             "goldfish-classroom@127.0.0.1"],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        threading.Thread(target=self.read, daemon=True).start()
        self.send(cmd="pictures", on=False)

    def read(self):
        while line := self.process.stdout.readline():
            header = json.loads(line)
            self.process.stdout.read(header.get("size", 0))
            if header.get("type") == "state" and header["internet"] != self.internet:
                states.append((time.monotonic(), header["internet"]))
                self.internet = header["internet"]

    def send(self, **message):
        try:
            self.process.stdin.write(json.dumps(message).encode() + b"\n")
            self.process.stdin.flush()
        except OSError:
            pass                # the tablet is not there yet

    def block(self, on):
        self.send(cmd="internet", on=on)
        return until(lambda: self.internet is on, 20)


def connect():
    end = time.monotonic() + 60
    while time.monotonic() < end:
        adb("forward", "tcp:47100", "tcp:47100")
        teacher = Teacher()
        until(lambda: teacher.internet is not None or teacher.process.poll() is not None, 5)
        if teacher.internet is not None:
            return teacher
        teacher.process.kill()
    check("the tablet can be reached", False)
    sys.exit(1)


loops = {}


def keep_asking():
    """Starts the loops, and again the ones that have ended. Returns whether requests arrive."""
    for number in range(8):
        if number not in loops or loops[number].poll() is not None:
            # 3003 is the group "inet", which the change of the user would drop.
            loops[number] = subprocess.Popen(
                ["adb", "shell", "su 2000,2000,3003 sh /data/local/tmp/ask.sh"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    count = len(hits)
    return until(lambda: len(hits) > count + 20, 30)


def since(start, end=None):
    """Requests after `start`, in ms."""
    return [round((at - start) * 1000) for at in list(hits) if start < at < (end or time.monotonic())]


def leaks(start):
    """Those of them that came while the newest word of the tablet was "blocked"."""
    told = list(states)
    return [round((at - start) * 1000) for at in list(hits)
            if at > start and next((on for when, on in reversed(told) if when <= at), False)]


def pid(process):
    return shell(f"pidof {process}").strip()


with tempfile.NamedTemporaryFile("w", suffix=".sh") as script:
    script.write("while [ ! -e /data/local/tmp/stop ]; do printf 'GET / HTTP/1.0\\r\\n\\r\\n' | "
                 f"timeout 2 nc -w 1 {OUTSIDE} {server.server_port} >/dev/null 2>&1; done\n")
    script.flush()
    shell("rm -f /data/local/tmp/stop")
    adb("push", script.name, "/data/local/tmp/ask.sh")
# Otherwise the app closes USB debugging at its next start, and the loops end with the connection.
shell(f"am broadcast -n {APP}/.E2eReceiver --es do open_usb")

teacher = connect()
if not keep_asking():
    check("the tablet reaches a public address", False)
    sys.exit(1)

refused, leaking, times = 0, [], []
for number in range(ROUNDS):
    asked = time.monotonic()
    if not teacher.block(True):
        refused += 1
        continue
    said = states[-1][0]
    times.append(round((said - asked) * 1000))
    time.sleep(1.5)
    found = leaks(said)
    if found:
        leaking.append(f"round {number}: {len(found)}, the last after {found[-1]} ms")
    teacher.block(False)
    if not keep_asking():
        check("the internet is back after the block", False, f"round {number}")
        sys.exit(1)
times.sort()
note(f"until \"blocked\": {times[len(times) // 2] if times else None} ms in the middle, {times[-1] if times else None} ms at most")
check(f"{ROUNDS} times blocked", refused == 0, f"{refused} times not")
check("nothing gets through once the tablet says \"blocked\"", not leaking, "; ".join(leaking))

through = []
# Nobody but the app may switch the Wi-Fi of a pupil tablet from Android 13 on, so this needs an admin.
shell(f"am broadcast -n {APP}/.E2eReceiver --es do admin")
for number in range(5):
    teacher.block(True)
    start = time.monotonic()
    shell("svc wifi disable")
    time.sleep(4)
    if shell("settings get global wifi_on").strip() != "0":
        through.append(f"round {number}: the Wi-Fi could not be switched off")
    shell("svc wifi enable")
    time.sleep(10)
    if since(start) or not teacher.internet:
        through.append(f"round {number}: {len(since(start))} requests, blocked: {teacher.internet}")
    teacher.block(False)
    keep_asking()
check("5 times Wi-Fi off and on: still blocked", not through, "; ".join(through))

through = []
for number in range(5):
    if not keep_asking() or not teacher.block(True):
        through.append(f"round {number}: not measured")
        continue
    time.sleep(1)
    old, start = pid(APP), time.monotonic()
    shell(f"kill -9 {old}")
    teacher.process.kill()
    teacher = connect()
    until(lambda: teacher.internet, 15)
    time.sleep(12)
    if since(start) or not teacher.internet or pid(APP) == old:
        through.append(f"round {number}: {len(since(start))} requests, blocked: {teacher.internet}, process {old}, now {pid(APP)}")
    teacher.block(False)
check("5 times the app dies: still blocked, and the tablet says so", not through, "; ".join(through))

wrong, back, admitted = [], [], []
for number in range(5):
    if not keep_asking() or not teacher.block(True):
        wrong.append(f"round {number}: not measured")
        continue
    time.sleep(1)
    old, start = pid(APP + ":block"), time.monotonic()
    shell(f"kill -9 {old}")
    if not until(lambda: states[-1][0] > start and states[-1][1], BACK_MS / 1000 + 10):
        wrong.append(f"round {number}: not back, process {old}")
        teacher.block(False)
        continue
    time.sleep(12)
    told = [round((when - start) * 1000) for when, on in states if when > start and not on]
    # The first moments are unavoidable: the tablet can only say what has already happened.
    late = [at for at in leaks(start) if at > told[0]]
    admitted.append(told[0])
    back.append(max(since(start), default=0))
    if late or len(told) != 1 or told[0] > ADMIT_MS or back[-1] > BACK_MS:
        wrong.append(f"round {number}: \"not blocked\" after {told} ms, open until {back[-1]} ms, {len(late)} requests after \"blocked\" again")
    teacher.block(False)
note(f"the block itself dies: \"not blocked\" after {admitted} ms, open until {back} ms")
check("5 times the block itself dies: the tablet says so and blocks again", not wrong, "; ".join(wrong))

shell("touch /data/local/tmp/stop")
teacher.process.kill()
os.unlink(known.name)
sys.stdout.flush()
os._exit(1 if failed else 0)
