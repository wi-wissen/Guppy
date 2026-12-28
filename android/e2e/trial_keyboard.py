#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: Fossify's keyboard with our two patches as the only one, in German, without a tap."""
import os
import trial_lib
from trial_lib import *  # noqa: F403

KEYS = "org.fossify.keyboard.debug"
IME = KEYS + "/org.fossify.keyboard.services.SimpleKeyboardIME"
GBOARD = "com.google.android.inputmethod.latin"

adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
adb("root")
time.sleep(3)
adb("wait-for-device")
say("installed: " + adb("install", "-r", os.environ["KEYBOARD_APK"], timeout=180).strip()[-200:])
shell("setprop persist.sys.locale de-DE; settings put system system_locales de-DE; setprop sys.boot_completed 0; stop; sleep 2; start")
time.sleep(20)
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240)
time.sleep(20)
os.environ["TRIAL_SECOND"] = "6"
from trial_basic import *  # noqa: F403,E402


def chosen():
    return shell("settings get secure default_input_method").strip()


def field(tag, *extras, wanted=True):
    shell(f"am start --activity-clear-task -n {APP}/.E2eFieldActivity {' '.join(extras)}")
    time.sleep(3)
    size = re.search(r"(\d+)x(\d+)", shell("wm size").splitlines()[-1])
    node = next((n for n in nodes() if int(size[2]) * .1 < n["y"] < int(size[2]) * .3 and n["x"] < int(size[1]) * .7 and n["package"] == APP), None)
    if node:
        finger(node["x"], node["y"])
    time.sleep(4)
    raw = subprocess.run(["adb", "exec-out", "screencap"], stdout=subprocess.PIPE, timeout=60).stdout
    wide, high = int.from_bytes(raw[:4], "little"), int.from_bytes(raw[4:8], "little")
    dots = raw[len(raw) - wide * high * 4:]
    # What Android claims is not enough. Keys change the colour many times along a line.
    lines = [[dots[(y * wide + x) * 4:(y * wide + x) * 4 + 3] for x in range(0, wide, 4)] for y in range(high * 7 // 10, high * 9 // 10, 20)]
    edges = max(sum(a != b for a, b in zip(line, line[1:])) for line in lines)
    result(f"{tag}: keys to be seen", (edges > 30) == wanted, f"edges {edges}; {chosen()}")
    picture(tag.replace(" ", "-")[:50])


PLAIN = ("--ez", "plain", "true")


@step("Chosen by Guppy as device owner only")
def _():
    shell("settings put secure show_ime_with_hard_keyboard 1")
    shell(f"cmd notification allow_listener {APP}/.notices.NoticeListener")
    shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS")
    say("language of Android: " + shell("getprop persist.sys.locale").strip() + "; before " + chosen())
    say("locked: " + basic("restrict", KEYS, value="settings_locked"))
    say("chosen: " + basic("secure", "default_input_method", value=IME))
    say("Google's hidden: " + basic("hide", GBOARD))
    time.sleep(3)
    result("it is the one", chosen() == IME, chosen())
    say("   " + basic("imes"))
    field("tablet", *PLAIN)
    say("copied: " + basic("copy", "Geheimnis") + " " + basic("copied"))
    field("copied", *PLAIN)
    field("copied password")


@step("Its settings")
def _():
    for page in ("SettingsActivity", "MainActivity", "ManageClipboardItemsActivity"):
        said = shell(f"am start -n {KEYS}/org.fossify.keyboard.activities.{page}")
        time.sleep(3)
        result(f"{page} does not stay", KEYS not in front(), f"{front()}; {said.strip()[-160:]}")
    shell(f"monkey -p {KEYS} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
    time.sleep(3)
    result("nor by its icon", KEYS not in front(), front())
    shell("input keyevent HOME")
    time.sleep(3)
    size = re.search(r"cur=(\d+)x(\d+)", shell("dumpsys window displays"))
    shell(f"input swipe {int(size[1]) // 2} {int(size[2]) * 2 // 3} {int(size[1]) // 2} {int(size[2]) // 6} 250")
    time.sleep(3)
    words = shown(80)
    result("no icon among all apps", "Keyboard" not in words and "Tastatur" not in words, words)
    picture("all-apps")
    shell("input keyevent HOME")


@step("After our reset")
def _():
    reset()
    result("still the one", chosen() == IME, chosen())
    field("reset", *PLAIN)
    result("nothing of the person before is copied", "Geheimnis" not in basic("copied"), basic("copied"))


@step("With the colour of a person")
def _():
    hook("choose_color", "--es", "color", "e62d42")
    time.sleep(8)
    shell("input keyevent SLEEP")
    time.sleep(4)
    shell("input keyevent WAKEUP; wm dismiss-keyguard")
    time.sleep(3)
    field("colour", *PLAIN)
    shell("cmd uimode night yes")
    time.sleep(4)
    field("dark", *PLAIN)
    shell("cmd uimode night no")


@step("As on a phone")
def _():
    shell("wm size 1080x2340; wm density 420")
    time.sleep(12)
    field("phone", *PLAIN)
    shell("wm size reset; wm density reset")
    time.sleep(4)


@step("After a restart")
def _():
    subprocess.run(["adb", "reboot"], timeout=60, check=False)
    time.sleep(20)
    adb("wait-for-device")
    until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240)
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    until(lambda: '"resetting":false' in hook("state"), 120)
    time.sleep(15)
    result("still the one", chosen() == IME, chosen())
    field("restarted", *PLAIN)
    result("and its settings are still closed", not shell(f"am start -n {KEYS}/org.fossify.keyboard.activities.SettingsActivity").count("Error") and until(lambda: KEYS not in front(), 5), front())


the_end()
