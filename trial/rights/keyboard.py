#!/usr/bin/env python3
"""What a keyboard forgets when its data are emptied. It reports, it does not judge."""
import sys, time, re
exec(open(__file__.replace("keyboard.py", "trial.py")).read().split("for apk in sys.argv")[0])
IME = "com.google.android.inputmethod.latin"


def settings(): return {k: sh(f"settings get secure {k}") for k in ("default_input_method", "enabled_input_methods", "selected_input_method_subtype")}
def data(): return sh(f"cd /data/data/{IME} 2>/dev/null && find . -type f | grep -viE 'cache|code_cache' | wc -l; du -sk /data/data/{IME} | cut -f1; ls /data/data/{IME}/databases /data/data/{IME}/files 2>/dev/null | tr '\n' ' '")
def shown(): return re.findall(r"mInputShown=(\w+)", sh("dumpsys input_method"))[:1]


def field():
    sh("am force-stop com.android.settings; am start -W -a android.settings.APP_SEARCH_SETTINGS"); time.sleep(4)
    top = sh("dumpsys activity activities | grep -m1 ResumedActivity")
    return shown(), re.findall(r"([\w.]+/[\w.]+)", top)[:1]


run("adb", "root"); time.sleep(3); run("adb", "wait-for-device")
say("Android", sh("getprop ro.build.version.release"), "| keyboard", sh(f"dumpsys package {IME} | grep -m1 versionName").strip())
say("languages of the device", sh("getprop ro.product.locale"), sh("settings get system system_locales"))
subtypes = sh(f"dumpsys input_method | grep -oE 'mSubtypeLocale=[a-zA-Z_-]+|SubtypeLocale:[^ ]+' | sort -u | head -8").split()
say("before", settings(), "|", data(), "|", field())
for word in ("e2espurwort", "e2espurwort", "e2espurwort"):
    sh(f"input text '{word}%s'"); time.sleep(1)
time.sleep(5)
say("files that know the word", sh(f"grep -rl e2espurwort /data/data/{IME} 2>/dev/null").split())
# A second language, as an admin would choose it: the enabled subtypes are a setting of Android, the layouts one of the keyboard.
say("enabled before", sh("ime list -s"), sh("settings get secure enabled_input_methods"))
say("clear", sh(f"pm clear {IME}")); time.sleep(4)
say("after", settings(), "|", data())
say("enabled after", sh("ime list -s"))
say("keyboard comes", field(), "| in front", sh("dumpsys window | grep mCurrentFocus").strip())
time.sleep(3)
sh("uiautomator dump /sdcard/ui.xml"); say("on the screen", re.findall(r'(?:text|content-desc)="([^"]{3,60})"', sh("cat /sdcard/ui.xml"))[:25])
say("clipboard of the keyboard", sh(f"ls /data/data/{IME}/databases 2>/dev/null | grep -i clip"))
say("complete")
