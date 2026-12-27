#!/usr/bin/env python3
"""Writes down what Android does. It reports, it does not judge."""
import os, re, subprocess, sys, time

APP = "trial.rights"


def run(*args, wait=60):
    try:
        done = subprocess.run(args, capture_output=True, text=True, timeout=wait)
        return (done.stdout + done.stderr).replace("\r", "").strip()
    except subprocess.TimeoutExpired:
        return "(no answer)"


def sh(text): return run("adb", "shell", text)
def say(*words): print("RESULT", *words, flush=True)


def do(what, more=""):
    answer = sh(f"am broadcast --receiver-foreground -n {APP}/trial.Commands --es do {what} {more}")
    found = re.search(r'data="(.*)"', answer, re.S)
    return found.group(1) if found else answer


def player(): return (sh("logcat -d -s TrialPlayer:I | tail -1").split("TrialPlayer: ") + ["nothing"])[1]


def muted():
    return " / ".join(l.strip()[:90] for l in sh("dumpsys audio | grep -i 'master.*mute\\|mute.*master'; dumpsys media.audio_flinger | grep -i 'master mute'").splitlines()[:5]) or "nothing"


def play():
    sh("input keyevent HOME"); sh("logcat -c"); time.sleep(1)
    sh("am start -W -n trial.player/trial.Player"); time.sleep(3)
    return player()


for apk in sys.argv[1:]: say("install", run("adb", "install", "-r", apk))
say("Android", sh("getprop ro.build.version.release"), sh("getprop ro.build.version.security_patch"))
say("before owner: dnd", do("dnd"), "| overlay op", do("op", "--es op android:system_alert_window"))
for _ in range(30):
    owner = sh(f"dpm set-device-owner {APP}/trial.Admin")
    if "Success" in owner: break
    time.sleep(4)
say("owner", owner.splitlines()[0] if owner else "")

say("overlay op", do("op", "--es op android:system_alert_window"))
say("overlay", do("overlay"), "| on screen:", sh("dumpsys window windows | grep -A12 trial-overlay | grep -E 'isOnScreen|isVisible' | head -2"))
do("overlay_off")
say("usage op", do("op", "--es op android:get_usage_stats"))
say("exact alarm", do("alarm"), "| battery", do("battery"))

say("dnd without any grant", do("dnd"), "| Android:", sh("settings get global zen_mode"))
say("dnd off again", do("dnd", "--ei filter 1"), "| Android:", sh("settings get global zen_mode"))

say("player", play())
say("pause key", do("key")); time.sleep(2); say("  player", player())
say("player", play())
say("focus", do("focus")); time.sleep(2); say("  player", player()); do("focus_back")
say("player", play())
say("mute", do("mute"), "| Android:", muted())
sh("input keyevent VOLUME_UP"); time.sleep(1)
say("  after the volume key", muted(), "| player", player())
say("unmute", do("mute", "--ez on false"))

say("sessions without the listener", do("sessions"))
say("owner allows the listener itself", do("listener"))
sh(f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS")
say("the same with WRITE_SECURE_SETTINGS", do("listener"))
say("written into the settings", do("secure_listener"))
sh("settings delete secure enabled_notification_listeners")
say("allowed over USB", sh(f"cmd notification allow_listener {APP}/trial.Notices"), "|", sh("settings get secure enabled_notification_listeners")); time.sleep(3)
say("player", play())
say("sessions with the listener", do("sessions", "--ez pause true")); time.sleep(2); say("  player", player())
say("complete")
