#!/usr/bin/env python3
"""Trial: does Android refuse the switch for notification access, depending on how the app was installed?"""
import os, time
from tablet import APP, adb, check, end, find, on_top, said, say, shell, shot, tap, until

APK = os.environ["GUPPY_APK"]
LISTENER = f"{APP}/{APP}.capture.NoteTrialListener"
ASSISTANT = "com.android.managedprovisioning"
adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
api = int(shell("getprop ro.build.version.sdk"))
print("assistant:", shell(f"pm list packages {ASSISTANT}; pm help | grep -iE 'package-source|-i PACKAGE'"))
adb("push", APK, "/data/local/tmp/guppy.apk")


def allowed():
    return "NoteTrialListener" in shell("settings get secure enabled_notification_listeners")


def install(source, installer):
    print(adb("uninstall", APP).strip())
    more = (f"--package-source {source} " if api >= 33 else "") + (f"-i {installer}" if installer else "")
    print("install", more, "->", shell(f"pm install -r {more} /data/local/tmp/guppy.apk").strip())
    time.sleep(3)
    print(shell(f"dumpsys package {APP} | grep -iE 'installerPackageName|packageSource|installInitiating' ; cmd appops get {APP} ACCESS_RESTRICTED_SETTINGS").strip(), flush=True)


def page(name):
    """Android's page for this app alone, as a person uses it."""
    shell("am force-stop com.android.settings; input keyevent HOME")
    print(shell(f"am start -W -a android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS --es android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME {LISTENER}").strip()[:400])
    time.sleep(4)
    print("page:", shell("dumpsys activity activities | grep ResumedActivity | head -1").strip(), said())
    shot(f"{name}-1")
    tap("Allow notification access"); time.sleep(3)
    print("after the tap:", said()); shot(f"{name}-2")
    if find("Allow"):
        tap("Allow"); time.sleep(3)
    print("at the end:", said())
    print(f"RESULT {name}: allowed={allowed()} appop={shell(f'cmd appops get {APP} ACCESS_RESTRICTED_SETTINGS').strip()}", flush=True)
    return allowed()


def off():
    shell(f"cmd notification disallow_listener {LISTENER}"); time.sleep(1)


if api >= 33:
    say("A file from the browser: the case that Android refuses")
    install(4, None); check("refused, so the trial can tell the difference", not page("download")); off()
    say("Installed by nobody known, as adb does")
    install(0, None); page("adb"); off()
say("As the assistant of the QR code does it: its own package, no source given")
install(0, ASSISTANT); check("allowed", page("assistant")); off()
say("The same as device owner")
print(shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver")); time.sleep(3)
check("allowed as device owner", page("owner"))
print("bound:", shell("dumpsys notification | grep -iE 'NoteTrialListener' | head -5"))
end()
