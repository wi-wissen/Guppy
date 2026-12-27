#!/usr/bin/env python3
"""Trial, not for main: what a pupil tablet does with the screen off, in light and deep idle, with the battery saver on
and after the app has died. It measures and prints; only few things are checked.

For a fresh emulator in the network of network.sh.
"""
import json
import os
import re
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time

from tablet import APP, OUT, adb, check, end, hook, own_address, reset_done, say, school_key, set_up, shell, state, until

START = time.monotonic()
API = int(os.environ.get("GUPPY_API", "36"))
OFF, ON = "input keyevent 223", "input keyevent 224"


def now():
    return time.monotonic() - START


def note(text):
    print(f"      [{now():7.1f}] {text}", flush=True)


class Watcher(threading.Thread):
    """A teacher that stays: connects again and again, with the pauses of the desktop app or of Guppy's teacher tablet."""

    def __init__(self, name, key, address, pause):
        super().__init__(daemon=True)
        self.label, self.key, self.address, self.pause = name, key, address, pause
        self.state, self.connected, self.process, self.log = {}, False, None, []
        self.want, self.pictures, self.frames, self.on = {}, False, 0, True
        with tempfile.NamedTemporaryFile("w", suffix=".known_hosts", delete=False) as known, open(key + ".pub", encoding="utf-8") as public:
            known.write("@cert-authority * " + public.read())
        self.known = known.name
        self.start()

    def say(self, text):
        self.log.append((now(), text))
        note(f"{self.label}: {text}")

    def command(self, *more):
        return ["ssh", "-T", "-p", "47100", "-i", self.key, "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes", "-o", "LogLevel=ERROR",
                "-o", "ConnectTimeout=5", "-o", "ServerAliveInterval=5", "-o", "ServerAliveCountMax=3",
                "-o", "HostKeyAlias=e2e-01", "-o", f"UserKnownHostsFile={self.known}", "-o", "GlobalKnownHostsFile=/dev/null",
                "-o", "StrictHostKeyChecking=yes", "-o", "HostKeyAlgorithms=ssh-ed25519-cert-v01@openssh.com",
                f"goldfish-classroom@{self.address}", *more]

    def run(self):
        failures = 0
        while True:
            if not self.on:
                time.sleep(0.2)
                continue
            self.process = subprocess.Popen(self.command(), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
            self.send(cmd="pictures", on=self.pictures)
            first = True
            while line := self.process.stdout.readline():
                header = json.loads(line)
                self.process.stdout.read(header.get("size", 0))
                if header.get("type") == "frame":
                    self.frames += 1
                    continue
                if header.get("type") != "state":
                    self.say(f"message {header}")
                    continue
                before, self.state = self.state, header
                if first:
                    first, failures, self.connected = False, 0, True
                    self.say("connected")
                    for name, on in self.want.items():
                        if header.get("locked" if name == "lock" else name) != on:
                            self.send(**({"cmd": "lock" if on else "unlock"} if name == "lock" else {"cmd": name, "on": on}))
                changed = {k: header.get(k) for k in ("locked", "picture", "internet") if before.get(k) != header.get(k)}
                if changed:
                    self.say(f"state {changed}")
            if self.connected:
                self.say("connection lost")
            self.connected = False
            self.process.kill()
            failures += 1
            time.sleep(self.pause(failures))

    def send(self, **message):
        try:
            self.process.stdin.write(json.dumps(message).encode() + b"\n")
            self.process.stdin.flush()
        except (OSError, AttributeError):
            pass

    def switch(self, name, on):
        self.want[name] = on
        if self.connected:
            self.send(**({"cmd": "lock" if on else "unlock"} if name == "lock" else {"cmd": name, "on": on}))

    def show(self, on):
        self.pictures = on
        self.send(cmd="pictures", on=on)

    def pause_it(self, off):
        self.on = not off
        if off and self.process:
            self.process.kill()

    def since(self, t, text):
        return next((round(at - t, 1) for at, said in self.log if at >= t and text in said), None)


def view(watcher):
    """A large view that takes every picture. Returns the process."""
    process = subprocess.Popen(watcher.command("view watch"), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)

    def exact(count):
        data = b""
        while len(data) < count:
            more = process.stdout.read(count - len(data))
            if not more:
                raise ValueError("ended")
            data += more
        return data

    def write(data):
        process.stdin.write(data)
        process.stdin.flush()

    def follow():
        try:
            exact(12)
            write(b"RFB 003.008\n")
            exact(exact(1)[0])
            write(b"\x01")
            exact(4)
            write(b"\x01")
            width, height = struct.unpack(">HH", exact(4))
            exact(16)
            exact(struct.unpack(">I", exact(4))[0])
            write(struct.pack(">BBHi", 2, 0, 1, 0))
            again = False
            while True:
                write(struct.pack(">BBHHHH", 3, again, 0, 0, width, height))
                again = True
                count = struct.unpack(">xxH", exact(4))[0]
                for _ in range(count):
                    _, _, w, h, encoding = struct.unpack(">HHHHi", exact(12))
                    if encoding == 0:
                        exact(w * h * 4)
                    else:
                        raise ValueError(f"encoding {encoding}")
        except (ValueError, OSError) as e:
            note(f"large view: {e}")

    threading.Thread(target=follow, daemon=True).start()
    return process


# --- What the tablet says

def pids():
    """Name of the process to its number."""
    found = {}
    for line in shell(f"ps -A -o PID,NAME | grep {APP}").splitlines():
        number, name = line.split()
        found[name.replace(APP, "app")] = int(number)
    return found


def uid():
    return int(re.search(r"userId=(\d+)|appId=(\d+)", shell(f"dumpsys package {APP}")).group(0).split("=")[1])


def counters():
    """Every thread: (process, tid, name) to (ticks of the CPU, how often it went to sleep by itself)."""
    found = {}
    script = "; ".join(f"for t in /proc/{pid}/task/*; do echo \"{name} $(cat $t/stat 2>/dev/null) | $(grep ^vol $t/status 2>/dev/null)\"; done"
                       for name, pid in pids().items())
    for line in shell(script).splitlines():
        parts = re.match(r"(\S+) (\d+) \((.*)\) \S (.*) \| voluntary_ctxt_switches:\s*(\d+)", line)
        if parts:
            rest = parts.group(4).split()
            found[parts.group(1), parts.group(2), parts.group(3)] = (int(rest[10]) + int(rest[11]), int(parts.group(5)))
    return found


def burden(name, seconds=60):
    """How much the app does in this time. A tick is 10 ms."""
    begin, at = counters(), time.monotonic()
    time.sleep(seconds)
    finish, took = counters(), (time.monotonic() - at) / 60
    ticks, wakes, by = 0, 0, {}
    for key, (cpu, slept) in finish.items():
        cpu0, slept0 = begin.get(key, (0, 0))
        ticks += cpu - cpu0
        wakes += slept - slept0
        label = f"{key[0]}/{re.sub(r'[0-9]+', '#', key[2])}"
        have = by.get(label, (0, 0))
        by[label] = have[0] + cpu - cpu0, have[1] + slept - slept0
    top = sorted(by.items(), key=lambda item: -item[1][1])[:8]
    print(f"LOAD  {name}: CPU {ticks * 10 / took:.0f} ms/min, {wakes / took:.0f} wakeups/min   "
          + ", ".join(f"{label} {slept / took:.0f} ({cpu * 10 / took:.0f} ms)" for label, (cpu, slept) in top), flush=True)


def idle():
    return shell("dumpsys deviceidle get light").strip() + "/" + shell("dumpsys deviceidle get deep").strip()


def standing():
    """What Android thinks of the app."""
    processes = shell(f"dumpsys activity processes {APP}")
    states = sorted(set(re.findall(r"curProcState=\d+|mCurProcState=\d+|setProcState=\d+|isFrozen=\w+|frozen=\w+", processes)))
    policy = [line.strip()[:220] for line in shell("dumpsys netpolicy").splitlines() if f"UID={UID} " in line or f"uid={UID} " in line or line.strip().startswith(f"{UID}:")]
    note(f"idle {idle()}  {states}  netpolicy {policy[:4]}")


def step(kind):
    """Goes into this kind of idle the way Android does, so that the screen ends it as on a real tablet."""
    for _ in range(12):
        if shell(f"dumpsys deviceidle get {kind}").strip() == "IDLE":
            break
        shell(f"dumpsys deviceidle step {kind}")
    note(f"forced {kind}: {idle()}")
    return shell(f"dumpsys deviceidle get {kind}").strip() == "IDLE"


def answers(timeout=1.0):
    try:
        socket.create_connection((ADDRESS, 47100), timeout).close()
        return True
    except OSError:
        return False


def found():
    said = subprocess.run(["avahi-browse", "-rpt", "_goldfish-classroom._tcp"], stdout=subprocess.PIPE, text=True, timeout=30).stdout
    return any(line.startswith("=;guppy0;IPv4;e2e-01") for line in said.splitlines())


def forget_who_is_there():
    subprocess.run(["sudo", "-n", "systemctl", "restart", "avahi-daemon"], check=False)
    time.sleep(2)


def guppy_log(since):
    return shell(f"logcat -d -v time -T '{since}' -s Guppy:* | grep -v '^---'")


def clock():
    return shell("date '+%m-%d %H:%M:%S.000'").strip()


def wake(name):
    """The screen goes on; how long until everything is right again."""
    t = now()
    shell(ON)
    shown = now() - t
    open_after = until_open = None
    limit = time.monotonic() + 45
    while time.monotonic() < limit:
        if answers(0.5):
            until_open = round(now() - t, 1)
            break
    until(lambda: DESKTOP.connected and TABLET.connected or not DESKTOP.on, 60)
    time.sleep(3)
    print(f"WAKE  {name}: key took {shown:.1f} s, port answers after {until_open} s, desktop connected after {DESKTOP.since(t, 'connected')} s, "
          f"teacher tablet after {TABLET.since(t, 'connected')} s, lock in force after {DESKTOP.since(t, chr(39) + 'locked' + chr(39) + ': True')} s; "
          f"idle now {idle()}", flush=True)


def ready():
    shell(ON)
    until(lambda: DESKTOP.connected and TABLET.connected, 60)
    for watcher in (DESKTOP, TABLET):
        watcher.want.clear()
    DESKTOP.send(cmd="unlock")
    DESKTOP.send(cmd="internet", on=False)
    time.sleep(3)


# --- Setup

folder = tempfile.mkdtemp()
key = school_key(folder)
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password"},
    "classroom.json": {"private_key": private},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
until(own_address, 30)
ADDRESS, UID = own_address(), uid()
note(f"address {ADDRESS}, uid {UID}, {shell('getprop ro.build.fingerprint').strip()}")
shell("settings put system screen_off_timeout 1800000")
time.sleep(20)

say("What Android has decided by itself")
print(shell(f"dumpsys deviceidle whitelist | grep -E 'wissen' || echo 'not on the list of deviceidle'").strip())
print("bucket " + shell(f"am get-standby-bucket {APP}").strip())
for bucket in ("rare", "restricted"):
    print(f"set {bucket}: " + shell(f"am set-standby-bucket {APP} {bucket}; am get-standby-bucket {APP}").strip().replace("\n", " "))
print("set inactive: " + shell(f"am set-inactive {APP} true; am get-inactive {APP}").strip())
print("the same with Chrome: " + shell("am set-standby-bucket com.android.chrome rare; am get-standby-bucket com.android.chrome; am set-inactive com.android.chrome true; am get-inactive com.android.chrome").strip().replace("\n", " "))
print("locks: " + shell(f"dumpsys power | grep -iE 'wake lock|_WAKE_LOCK' | grep -i wissen; dumpsys wifi | grep -iE 'multicaster|Multicast(En|Dis)abled|lock owners' | head").strip())
print("alarms and jobs: " + shell(f"dumpsys alarm | grep -c {APP}; dumpsys jobscheduler | grep -c {APP}").strip().replace("\n", " "))
print("times of idle: " + " ".join(re.findall(r"(?:light_after_inactive_to|light_pre_idle_to|light_idle_to|light_max_idle_to|inactive_to|sensing_to|locating_to|motion_inactive_to|idle_after_inactive_to|idle_pending_to|idle_to|max_idle_to|wait_for_unlock)=\S+", shell("dumpsys deviceidle"))))
print("keyguard: " + shell("dumpsys window | grep -iE 'mShowingLockscreen|isKeyguardShowing|KeyguardShowing' | head -3").strip())

DESKTOP = Watcher("desktop", key, ADDRESS, lambda _: 5)
TABLET = Watcher("teacher tablet", key, ADDRESS, lambda n: min(5 * n, 30) + 1.5)
check("both teachers are connected", until(lambda: DESKTOP.connected and TABLET.connected, 40))
shell("dumpsys battery unplug")
time.sleep(10)


say("By itself: how fast this Android goes to sleep")
begin = now()
shell(OFF)
last = ""
while now() - begin < (420 if API >= 34 else 330):
    here = idle()
    if here != last:
        note(f"{now() - begin:4.0f} s after the screen went off: {here}")
        last = here
    time.sleep(3)
print(f"RESULT by itself: desktop lost after {DESKTOP.since(begin, 'lost')} s, teacher tablet after {TABLET.since(begin, 'lost')} s", flush=True)
standing()
wake("by itself")
ready()

if API < 34:
    for attempt in range(5):
        shell(OFF)
        step("deep")
        time.sleep(50 + 11 * attempt)
        DESKTOP.switch("lock", True)
        TABLET.switch("lock", True)
        wake(f"deep, attempt {attempt + 1}")
        ready()

say("The picture when the screen goes off")
DESKTOP.show(True)
for attempt in range(5):
    until(lambda: DESKTOP.state.get("picture") == "ok", 20)
    time.sleep(4)
    begin = now()
    shell(OFF)
    time.sleep(8)
    print(f"RESULT picture, attempt {attempt + 1}: {[(round(at - begin, 1), said) for at, said in DESKTOP.log if at >= begin]}, at the end {DESKTOP.state.get('picture')}", flush=True)
    shell(ON)
    time.sleep(3)
DESKTOP.show(False)
ready()

say("Without the accessibility service")
shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS; settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0")
time.sleep(10)
until(lambda: DESKTOP.connected and TABLET.connected, 60)
note(f"accessibility {state().get('accessibility')}, connected {DESKTOP.connected}")
begin = now()
shell(OFF)
time.sleep(5)
step("light")
time.sleep(25)
standing()
print(f"RESULT without accessibility service, light idle: desktop lost after {DESKTOP.since(begin, 'lost')} s, port answers {answers(2)}", flush=True)
wake("without accessibility service")
with open(f"{OUT}/guppy.log", "w", encoding="utf-8") as f:
    f.write(shell("logcat -d -v time -s Guppy:* AndroidRuntime:E"))
shell("dumpsys battery reset")
end()
