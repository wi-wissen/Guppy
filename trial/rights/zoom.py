#!/usr/bin/env python3
"""Magnification by an accessibility service, without the setting. It reports, it does not judge."""
import hashlib, subprocess, sys, time
sys.argv, apks = sys.argv[:1], sys.argv[1:]
exec(open(__file__.replace("zoom.py", "trial.py")).read().split("for apk in sys.argv")[0])


def picture():
    png = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True, timeout=60).stdout
    return hashlib.sha256(png[16:]).hexdigest()[:8] + f" ({len(set(png[16:][i:i+4] for i in range(0, len(png) - 16, 4004)))} colours)"


say("install", run("adb", "install", "-r", apks[0]))
say("Android", sh("getprop ro.build.version.release"))
sh(f"settings put secure enabled_accessibility_services {APP}/trial.Zoom; settings put secure accessibility_enabled 1"); time.sleep(4)
sh("am start -W -a android.settings.DATE_SETTINGS"); time.sleep(4)
say("setting for magnification:", sh("settings get secure accessibility_display_magnification_enabled"))
say("plain", do("zoom"), picture())
say("twice", do("zoom", "--ef scale 2.0"), picture())
say("corner", do("zoom", "--ef x 300 --ef y 300"), picture())
size = sh("wm size").split()[-1].split("x"); say("size", size)
sh("input swipe 600 600 300 600 400"); time.sleep(1); say("after a finger", do("zoom"), picture())
sh("am start -W -a android.settings.SOUND_SETTINGS"); time.sleep(3); say("after another page", do("zoom"), picture())
sh("input keyevent HOME"); time.sleep(2); say("after home", do("zoom"), picture())
do("zoom", "--ef scale 2.0"); sh("input keyevent SLEEP"); time.sleep(2); sh("input keyevent WAKEUP"); time.sleep(2); say("after the screen was off", do("zoom"))
do("zoom", "--ef scale 2.0"); say("restored", do("zoom", "--ef scale 1.0"), picture())
do("zoom", "--ef scale 2.0"); sh("settings delete secure enabled_accessibility_services"); time.sleep(3); say("service gone", do("zoom"), picture(), sh("dumpsys accessibility | grep -i -m3 'scale'"))
say("complete")
