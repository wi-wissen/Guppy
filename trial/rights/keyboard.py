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


def one(*words): say(*[re.sub(r"\s+", " ", str(w)) for w in words])


def tap_field():
    """A new touch into the field, as a person does; says after how many seconds the keyboard is there."""
    sh("am force-stop com.android.settings.intelligence; am force-stop com.google.android.settings.intelligence; am start -W -a android.settings.APP_SEARCH_SETTINGS")
    began = time.monotonic()
    while time.monotonic() - began < 40:
        if shown() == ["true"]: return f"after {time.monotonic() - began:.0f} s"
        sh("uiautomator dump /sdcard/ui.xml >/dev/null"); found = re.search(r'class="android.widget.(?:AutoComplete|Edit)[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', sh("cat /sdcard/ui.xml"))
        if found: a, b, c, d = map(int, found.groups()); sh(f"input tap {(a + c) // 2} {(b + d) // 2}")
        time.sleep(1.5)
    return "not within 40 s"


run("adb", "root"); time.sleep(3); run("adb", "wait-for-device")
one("Android", sh("getprop ro.build.version.release"))
dump = sh("dumpsys input_method")
german = re.findall(r"[^\n]*(?:de_DE|=de\b|\bde-DE)[^\n]*", dump)[:3]
one("German in the keyboard's list:", german)
ids = sorted(set(re.findall(r"mSubtypeId=(-?\d+)", " ".join(german))))
if ids:
    now = sh("settings get secure enabled_input_methods").split(":")
    now = [n + "".join(";" + i for i in ids[:1] if i not in n) if n.startswith(IME) else n for n in now]
    sh(f"settings put secure enabled_input_methods '{':'.join(now)}'"); time.sleep(2)
one("before", settings(), "keyboard", tap_field())
for turn in (1, 2, 3):
    sh("input keyevent HOME"); time.sleep(1)
    one(f"clear {turn}", sh(f"pm clear {IME}"), "keyboard", tap_field())
one("after", settings())
sh("input keyevent HOME"); sh(f"pm clear {IME}"); run("adb", "reboot"); time.sleep(20); run("adb", "wait-for-device", wait=240)
for _ in range(90):
    if sh("getprop sys.boot_completed") == "1": break
    time.sleep(2)
time.sleep(10); one("after a restart", settings(), "keyboard", tap_field())
sh("uiautomator dump /sdcard/ui.xml"); one("on the screen", re.findall(r'(?:text|content-desc)="([^"]{3,60})"', sh("cat /sdcard/ui.xml"))[:25])
say("complete")
