#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""An admin installs apps that come in several parts (.apks, .xapk), one of them with an extra file, and a reset keeps them.

    GUPPY_APK      the test build
    ANDROID_HOME   the Android SDK, for the app
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator. The app is built here, nothing is loaded.
"""
import os
import re
import subprocess
import tempfile
import time
import zipfile

from tablet import APP, adb, build_app, check, end, find, hook, newest, on_top, reset_done, said, sees, set_up, shell, shot, state, tap, until

NAME = "org.example.parts"
folder = tempfile.mkdtemp()
SOURCE = """package org.example.parts;
public class Main extends android.app.Activity {}
"""

# Only the app itself can say whether it finds its extra file.
LARGE = "org.example.large"
LARGE_SOURCE = """package org.example.large;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
public class Main extends android.app.Activity {
    @Override public void onResume() {
        super.onResume();
        File file = new File(getObbDir(), "main.7.org.example.large.obb");
        try (FileInputStream in = new FileInputStream(file)) {
            Log.i("Large", "found " + file.length() + " " + in.read());
        } catch (Exception e) {
            Log.i("Large", "missing " + e);
        }
    }
}
"""
LAUNCHER = ('<activity android:name=".Main" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN" />'
            '<category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity>')


def part(split, processor=None):
    """A part of the app, signed with the same key: without code, as parts for a processor, a density or a language are."""
    here = os.path.join(folder, split)
    os.makedirs(here)
    manifest, raw, apk = (os.path.join(here, name) for name in ("AndroidManifest.xml", "raw.apk", split + ".apk"))
    with open(manifest, "w", encoding="utf-8") as file:
        file.write(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{NAME}" split="{split}">'
                   '<uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34" /><application android:hasCode="false" android:extractNativeLibs="true" /></manifest>')
    subprocess.run([newest("build-tools/*/aapt2"), "link", "-o", raw, "--manifest", manifest, "-I", newest("platforms/*/android.jar")], check=True)
    if processor:
        with zipfile.ZipFile(raw, "a", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr(f"lib/{processor}/libexample.so", b"\x7fELF" + bytes(2000))
    subprocess.run([newest("build-tools/*/zipalign"), "-f", "4", raw, apk], check=True)
    subprocess.run([newest("build-tools/*/apksigner"), "sign", "--ks", f"{folder}/{NAME}.p12", "--ks-pass", "pass:e2e-test", apk], check=True)
    return apk


def archive(name, *files, extra=None):
    path = os.path.join(folder, name)
    with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as result:
        result.writestr("manifest.json", "{}")
        for file in files:
            result.write(file, os.path.basename(file))
        if extra:
            result.writestr(*extra)
    print(adb("push", path, f"/sdcard/Download/{name}").strip().splitlines()[-1:], flush=True)


def finger(x, y):
    for down in (1, 0):
        adb("emu", "event", "mouse", str(x), str(y), "0", str(down))
        time.sleep(0.1)


def choose(file):
    """From "Geräte-Einrichtung" through Android's file dialog."""
    tap("Install an app")
    if not check("Android's file dialog opens", until(lambda: on_top("documentsui"), 20), said()):
        return
    time.sleep(3)
    if not find(file):
        if find("Show roots"):
            tap("Show roots")
        for place in ("Downloads", "Download"):
            if find(place):
                tap(place)
                break
    target = until(lambda: find(file), 15) and find(file)
    if check(f"{file} is in it", target, said()):
        finger(target.x, target.y)


with open(os.path.join(folder, "Main.java"), "w", encoding="utf-8") as source:
    source.write(SOURCE)
base = build_app(folder, NAME, f'<application android:label="Parts">{LAUNCHER}</application>', folder)
parts = [part("config.x86_64", "x86_64"), part("config.arm64_v8a", "arm64-v8a"), part("config.de"), part("config.fr"), part("config.xhdpi")]
os.makedirs(os.path.join(folder, "large"))
with open(os.path.join(folder, "large", "Main.java"), "w", encoding="utf-8") as source:
    source.write(LARGE_SOURCE)
large = build_app(os.path.join(folder, "large"), LARGE, f'<application android:label="Large">{LAUNCHER}</application>', os.path.join(folder, "large"))

set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}}, os.environ["GUPPY_APK"])
check("the first reset is done", until(reset_done, 180), state())
archive("parts.xapk", base, *parts)
archive("foreign.apks", base, part("config.riscv64", "riscv64"))  # the emulator translates ARM code
archive("large.xapk", large, extra=(f"Android/obb/{LARGE}/main.7.{LARGE}.obb", b"\x07" * 5_000_000))


def extra_file():
    shell("logcat -c; am force-stop " + LARGE)
    shell(f"am start -n {LARGE}/.Main")
    answers = []
    until(lambda: answers.extend(re.findall(r"(?:found|missing) .*", shell("logcat -d -v raw -s Large:I"))) or answers, 20)
    shell("input keyevent HOME")
    return answers and answers[0].strip()


def banned():
    return "no_install_unknown_sources" in shell("dumpsys user")

print("\n== An admin installs it", flush=True)
shell(f"am start -n {APP}/.AdminActivity")
until(lambda: on_top("AdminActivity"), 20)
time.sleep(2)
shell("input text e2e-password; input keyevent ENTER")
sees("Apps", seconds=30)
tap("Apps")
choose("foreign.apks")
check("an app for other processors is refused", sees("Refused: the file is for other processors", seconds=30), said())
shot("archive-refused")
tap("Close")
choose("parts.xapk")
check("the admin sees what it is", sees(NAME, seconds=60), said())
shot("archive-ready")
check("nothing is installed before", NAME not in shell("pm list packages"))
tap("Install")
check("it is installed", until(lambda: f"package:{NAME}" in shell("pm list packages").split(), 60), said())
sees("Close", seconds=20)
shot("archive-done")
tap("Close")
choose("large.xapk")
check("the extra file is named", sees("1 extra file (OBB)", seconds=60), said())
shot("archive-large")
tap("Install")
check("the large app is installed", sees("Close", seconds=60) and f"package:{LARGE}" in shell("pm list packages").split(), said())
tap("Close")
check("unknown sources are forbidden again", banned())
seen = extra_file()
check("the app finds its extra file", seen == "found 5000000 7", (seen, shell("logcat -d -s Guppy:W | tail -5")))
splits = re.search(r"splits=\[(.*?)\]", shell(f"dumpsys package {NAME}"))
check("with the parts for this tablet and no others", splits and {it.strip().split(":")[0] for it in splits[1].split(",")} == {"base", "config.x86_64", "config.de", "config.xhdpi"}, splits and splits[0])
shell(f"am start -n {NAME}/.Main")
check("and opens", until(lambda: on_top(NAME), 20))
hook("reset")
time.sleep(3)
check("a reset", until(reset_done, 180), state())
check("keeps the apps, although no list names them", {f"package:{NAME}", f"package:{LARGE}"} <= set(shell("pm list packages").split()))
seen = extra_file()
check("with the extra file", seen == "found 5000000 7", seen)
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[-800:])
end()
