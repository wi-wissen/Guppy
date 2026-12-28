#!/usr/bin/env python3
"""Trial, not for main: may Guppy put the extra files of an app (OBB) where the app finds them?"""
import os
import tempfile
import time

from tablet import APP, adb, build_app, check, hook, on_top, reconnect, reset_done, said, set_up, shell, shot, state, tap, until, boot_count

READER = "org.example.reader"
SOURCE = """package org.example.reader;
import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
public class Main extends Activity {
    public void onCreate(Bundle state) {
        super.onCreate(state);
        File file = new File(getObbDir(), "main.1.test.obb");
        try (FileInputStream in = new FileInputStream(file)) {
            Log.i("Reader", "sees " + file.length() + " first " + in.read());
        } catch (Exception e) {
            Log.i("Reader", "sees nothing: " + e);
        }
        finish();
    }
}
"""
folder = tempfile.mkdtemp()
open(folder + "/Main.java", "w").write(SOURCE)
apk = build_app(folder, READER, '<application android:label="Reader"><activity android:name=".Main" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity></application>', folder)
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
print(adb("install", "-r", apk))


def reads():
    shell(f"am start -n {READER}/.Main")
    time.sleep(3)
    return shell("logcat -d -v raw -s Reader:I | tail -1").strip()


set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}, "android.json": {"apps": []}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
def apart(more=""):
    hook("obb_apart", f"--es package {READER} {more}")
    time.sleep(3)
    return shell("logcat -d -v raw -s TrialObb:I | tail -1").strip()


print("rights", shell(f"pm grant {APP} android.permission.READ_EXTERNAL_STORAGE; pm grant {APP} android.permission.WRITE_EXTERNAL_STORAGE; dumpsys package {APP} | grep EXTERNAL_STORAGE"))
print("== without the appop, apart:", apart("--ez open true"), "|", reads(), flush=True)
hook("unknown_sources")
time.sleep(4)
print("the page while it is open:", shell("dumpsys activity activities | grep -m1 ResumedActivity").strip(), said(), flush=True)
shot("unknown-sources")
shell("input keyevent HOME")
print(shell(f"cmd appops set {APP} REQUEST_INSTALL_PACKAGES allow; cmd appops get {APP} REQUEST_INSTALL_PACKAGES"))
time.sleep(12)
until(lambda: state().get("finished"), 90)
print("== with the appop, apart:", apart(), "|", reads(), flush=True)
hook("reset")
time.sleep(3)
until(reset_done, 180)
print("== after a reset the app", reads(), flush=True)
boot = boot_count()
adb("reboot")
time.sleep(20)
reconnect(boot + 1)
until(reset_done, 240)
print("== after a restart the app", reads(), "| once more:", shell(f"cmd appops get {APP} REQUEST_INSTALL_PACKAGES").strip(), apart(), "|", reads(), flush=True)
