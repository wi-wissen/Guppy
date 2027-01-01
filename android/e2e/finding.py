#!/usr/bin/env python3
"""A pupil tablet is found: this computer looks for it with Avahi, as Goldfish OS does, and connects to the address
that the tablet itself has announced. No "adb forward", and nobody tells an address.

    GUPPY_APK      the test build
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator in the network of network.sh.
"""
import os
import subprocess
import tempfile
import time

from tablet import APP, Teacher, adb, check, end, hook, own_address, reset_done, say, school_key, set_up, shell, state, until

SERVICE = "_goldfish-classroom._tcp"


def found():
    """What Avahi hears in this moment: name to (address, port, texts), only from the shared network."""
    said = subprocess.run(["avahi-browse", "-rpt", SERVICE], stdout=subprocess.PIPE, text=True, timeout=30).stdout
    parts = [line.split(";") for line in said.splitlines() if line.startswith("=;guppy0;IPv4;")]
    return {part[3]: (part[7], int(part[8]), part[9]) for part in parts}


def log():
    return shell(f"logcat -d -v time --pid=$(pidof {APP}) | grep -iE 'mdns|classroom|announced' | tail -20")


key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
adb("root")
time.sleep(2)
adb("wait-for-device")
if not check("the tablet is in this computer's network", until(own_address, 30), shell("ip -4 -o addr show")):
    end()
check("nobody is there before the setup", "e2e-01" not in found(), found())
set_up({
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
    "classroom.json": {"private_key": private},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())

say("Found")
if not check("the tablet announces itself", until(lambda: "e2e-01" in found(), 30), log()):
    end()
address, port, texts = found()["e2e-01"]
print(f"      {address} {port} {texts}")
check("with its own address", address == own_address(), (address, own_address()))
check("port, room and seat", port == 47100 and '"room=e2e"' in texts and '"seat=01"' in texts and '"boot=' in texts, (port, texts))
teacher = Teacher(key, "e2e-01", address)
check("a teacher can connect there", until(lambda: teacher.state, 20), log())
teacher.send(cmd="lock")
check("and lock it", teacher.becomes("locked", True) and state().get("locked_page"), teacher.state)
teacher.send(cmd="unlock")
check("and unlock it", teacher.becomes("locked", False), teacher.state)
teacher.close()
check("the device test says so too", hook("network") == "ok", hook("network"))

say("The screen goes off")


def locks():
    """What keeps the tablet busy: Guppy's wake locks, and its lock that lets every multicast packet of the network in."""
    return shell("dumpsys power | grep _WAKE_LOCK | grep guppy; dumpsys wifi | grep 'Multicaster{guppy'").strip()


def idle(kind):
    """Goes to sleep the way Android does, so that the screen ends it as on a real tablet."""
    return until(lambda: shell(f"dumpsys deviceidle step {kind}; dumpsys deviceidle get {kind}").strip().endswith("IDLE"), 20)


OFF, ON = "input keyevent SLEEP", "input keyevent WAKEUP"
teacher = Teacher(key, "e2e-01", address)
until(lambda: teacher.state, 20)
teacher.send(cmd="pictures", on=True)
check("the teacher sees the screen", teacher.becomes("picture", "ok"), teacher.state)
shell(OFF)
check("on the charger the teacher sees that the screen is off", teacher.becomes("picture", "off"), teacher.state)
time.sleep(8)
check("still, after all pictures on their way have arrived", teacher.state.get("picture") == "off", teacher.state)
check("and nothing is recorded any more", not state().get("recording"), state())
teacher.send(cmd="lock")
check("a tablet on the charger can be locked with its screen off", teacher.becomes("locked", True) and not teacher.asleep, teacher.state)
shell("dumpsys battery unplug")
check("off the charger it says that it goes to sleep", until(lambda: teacher.asleep, 10), log())
check("and ends the connection", until(lambda: teacher.process.poll() is not None, 10))
check("nothing keeps it awake", until(lambda: not locks(), 5), locks())
check("it has said goodbye", until(lambda: "e2e-01" not in found(), 10), found())
for kind in ("light", "deep"):
    check(f"{kind} idle", idle(kind), shell("dumpsys deviceidle | grep mState"))
time.sleep(20)
check("the lock stays while it sleeps", state().get("locked_page"), state())
late = Teacher(key, "e2e-01", address)
check("nobody gets in", not until(lambda: late.state, 6), late.state)
late.close()
times = []
for attempt in range(3):
    begin = time.monotonic()
    shell(ON)
    seen = until(lambda: "e2e-01" in found(), 20) and time.monotonic() - begin
    teacher = Teacher(key, "e2e-01", address)
    back = until(lambda: teacher.state, 20) and time.monotonic() - begin
    times.append((round(seen, 1), round(back, 1)))
    if attempt == 0:
        check("the lock is still there", teacher.state.get("locked"), teacher.state)
        teacher.send(cmd="unlock")
        teacher.becomes("locked", False)
    time.sleep(2)
    if attempt < 2:
        shell(OFF)
        until(lambda: teacher.asleep, 10)
        idle("deep")
        time.sleep(5)
print(f"      seconds from the key until it is found, and until a teacher is connected: {times}")
check("found and connected soon after it wakes", all(seen and back and back < 8 for seen, back in times), times)
teacher.close()
shell("dumpsys battery reset")

say("The network goes and comes")


def left():
    """The addresses that are left. Android takes the networks away in its own time, and there are two of them."""
    shell("svc wifi disable; svc data disable; ip address flush dev eth0")
    return shell("ip -4 -o addr show | grep -v ' lo '").strip()


# Nobody but the app may switch the Wi-Fi of a pupil tablet from Android 13 on, so this needs an admin.
hook("admin")
check("both networks are gone", until(lambda: not left(), 40), left())
begin = time.monotonic()
said = []
named = until(lambda: said.append(hook("network")) or "no network" in said[-1], 10)
check("without a network the device test names the cause", named, (said, shell("ip -4 -o addr show")))
print(f"      after {time.monotonic() - begin:.0f} s, asked {len(said)} times")
# Avahi remembers for minutes who left without a word. Without its memory, what it finds later is newly announced.
subprocess.run(["sudo", "-n", "systemctl", "restart", "avahi-daemon"], check=True)
time.sleep(3)
check("and nobody finds the tablet", "e2e-01" not in found(), found())
shell("svc wifi enable; svc data enable")
if not until(own_address, 10):  # Android 11 does not ask for one again on this interface
    print("      " + shell(f"ip link set eth0 up; ip address add {address}/24 broadcast + dev eth0; ip -4 -o addr show dev eth0"))
check("it is found again by itself", until(lambda: found().get("e2e-01", ("none",))[0] == own_address(), 90), (found(), shell("ip -4 -o addr show"), log()))
check("the device test is content again", until(lambda: hook("network") == "ok", 30), hook("network"))
print(log())

say("Many changes of the network")
# Each one closes the socket under the thread that listens. Android ended the whole app when that thread was gone in
# the same moment (job of run 52118013069: "invalid pthread_t passed to pthread_kill").
pid = shell(f"pidof {APP}").strip()
answers = []
for _ in range(20):
    answers.append(hook("networks", "--es times 500"))
    if shell(f"pidof {APP}").strip() != pid:
        break
time.sleep(3)
check("the app lives through 10000 of them", answers == ["ok"] * 20 and shell(f"pidof {APP}").strip() == pid,
      (len(answers), answers[-1], shell("logcat -d -b crash -v brief | head -40")))
check("and the tablet is still found", until(lambda: found().get("e2e-01", ("none",))[0] == own_address(), 60), (found(), log()))
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])
end()
