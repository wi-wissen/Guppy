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
    "admin.json": {"password": "e2e-password"},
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

say("The network goes and comes")
# Nobody but the app may switch the Wi-Fi of a pupil tablet from Android 13 on, so this needs an admin.
hook("admin")
shell("svc wifi disable; svc data disable")
check("the Wi-Fi is off", until(lambda: shell("settings get global wifi_on").strip() == "0", 20), shell("settings get global wifi_on"))
until(lambda: not own_address(), 20)
shell("ip address flush dev eth0")
time.sleep(3)
said = hook("network")
check("without a network the device test names the cause", "no network" in said, said)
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
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-800:])
end()
