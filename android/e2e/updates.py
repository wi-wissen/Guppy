#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Updates of Android itself: the rule for them, what Android says about them, and "update now".

    GUPPY_APK       the test build
    ANDROID_HOME    the Android SDK, for the stand-in of the update service
    GUPPY_OUT       directory for screenshots and logs (default: e2e-out)

For a fresh emulator. There is no update for an emulator. So a small program does as root what the update service of a real
tablet does: it tells Android that an update is waiting. From there on everything is Android's own. That Android then installs
it at the right time can only be seen on a real tablet (docs/DEVICE-TEST.md).
"""
import json
import os
import re
import tempfile
import time

from tablet import APP, Teacher, adb, boot_count, build_app, check, end, hook, reconnect, reset_done, say, school_key, set_up, shell, shot, state, until, windows

SERVICE = "org.example.ota"
SOURCE = """package org.example.ota;
import android.os.IBinder;
public class Main {
    public static void main(String[] args) throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "device_policy");
        Object policies = Class.forName("android.app.admin.IDevicePolicyManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
        Class<?> info = Class.forName("android.app.admin.SystemUpdateInfo");
        Object update = info.getMethod("of", long.class).invoke(null, Long.parseLong(args[0]));
        Class.forName("android.app.admin.IDevicePolicyManager").getMethod("notifyPendingSystemUpdate", info).invoke(policies, update);
        System.out.println("told");
    }
}
"""
MANIFEST = '<application android:label="Updates" />'
NIGHT, AT_ONCE = ("2", "60", "300"), "1"


def rule():
    """Type, and for a window its minutes after midnight."""
    found = re.search(r"SystemUpdatePolicy \(type: (\d), windowStart: (-?\d+), windowEnd: (-?\d+)", shell("dumpsys device_policy"))
    return found.groups() if found else None


def waits(days):
    """An update is waiting for so many days; None: there is none any more."""
    path = shell(f"pm path {SERVICE}").strip().removeprefix("package:")
    when = -1 if days is None else f"$(( $(date +%s) - {days * 86_400} ))000"  # Android's shell counts in 32 bits
    return shell(f"CLASSPATH={path} app_process / {SERVICE}.Main {when}").strip()


def versions():
    """What the school server is told."""
    try:
        return json.loads(hook("versions"))
    except ValueError:
        return {}


def log():
    return shell("logcat -d -v time -s Guppy:* | tail -20")


def connect():
    global teacher
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(8):
        teacher = Teacher(key, "e2e-01")
        if until(lambda: teacher.state, 10):
            return True
    return False


key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
source = tempfile.mkdtemp()
with open(os.path.join(source, "Main.java"), "w", encoding="utf-8") as f:
    f.write(SOURCE)
answer = adb("install", "-r", build_app(tempfile.mkdtemp(), SERVICE, MANIFEST, source))
check("the stand-in of the update service is there", "Success" in answer, answer)
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"}, "classroom.json": {"private_key": private}}, os.environ["GUPPY_APK"])
until(reset_done, 120)

say("By itself")
check("Android installs at night, from one to five", rule() == NIGHT, rule())
check("a teacher connects", connect())
check("the versions stand apart", versions().get("image_version", "").startswith("Guppy ") and versions().get("android_version") == shell("getprop ro.build.version.release").strip(), versions())
check("with the security patch", versions().get("android_patch") == shell("getprop ro.build.version.security_patch").strip(), versions())
check("and no update", versions().get("android_state") == "current" and "android_waiting_since" not in versions(), versions())
ended = shell("getprop ro.build.version.sdk").strip() == "30"
check("the end of support where there is one", (versions().get("android_support_end") == "2024-02-05") == ended, versions())
teacher.send(cmd="update")
time.sleep(5)
check("where nothing is waiting \"update now\" leaves the rule as it is", rule() == NIGHT, rule())

say("An update is waiting")
told = waits(2)
check("Android is told", told == "told", told)
check("and Guppy hears of it at once", until(lambda: versions().get("android_state") == "waiting", 20), (versions(), log()))
day = shell(f"date -d @$(( $(date +%s) - {2 * 86_400} )) +%F").strip()
check("with the day", versions().get("android_waiting_since") == day, (day, versions()))
check("the rule stays", rule() == NIGHT, rule())

say("Update now")
teacher.send(cmd="update")
check("Android may install at once", until(lambda: (rule() or ("",))[0] == AT_ONCE, 15), (rule(), log()))
check("Guppy says so", until(lambda: versions().get("android_state") == "installing", 10), versions())
check("a notice says that the tablet will restart", until(lambda: windows("note"), 10), windows())
time.sleep(1)
shot("updates-notice")
boot = boot_count()
adb("reboot")
time.sleep(5)
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
reconnect(boot + 1)
until(reset_done, 120)
check("after the restart it is the night again", until(lambda: rule() == NIGHT, 30), (rule(), log()))
waits(None)
check("the teacher connects again", connect())
check("no update any more", until(lambda: versions().get("android_state") == "current", 20), versions())
teacher.process.kill()

say("Off every night")
waits(20)
run = f"cmd jobscheduler run -f {APP} 3"
shell(run)
time.sleep(5)
check("nothing while somebody has the tablet", rule() == NIGHT, (rule(), log()))
teacher.process.kill()
time.sleep(3)
shell("input keyevent SLEEP")
time.sleep(3)
shell(run)
time.sleep(5)
check("nor when it was laid aside a moment ago", rule() == NIGHT, (rule(), log()))
hook("unused")
connect()
shell(run)
time.sleep(5)
check("nor while a teacher is connected", rule() == NIGHT, (rule(), log()))
teacher.process.kill()
time.sleep(5)
print("note ", shell(run).strip())
check("it is installed when nobody does", until(lambda: (rule() or ("",))[0] == AT_ONCE, 20), (rule(), log()))
shell("input keyevent WAKEUP")
check("whoever takes the tablet before that keeps it", until(lambda: rule() == NIGHT, 20), (rule(), log()))
end()
