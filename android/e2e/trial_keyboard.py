#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: can Guppy make another keyboard the only one, in German, without a tap? Android itself is
German here. First with what a device owner may do (a tablet set up with a QR code), then with the right that USB gives."""
import os
import trial_lib
from trial_lib import *  # noqa: F403

adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
adb("root")
time.sleep(3)
adb("wait-for-device")
shell("setprop persist.sys.locale de-DE; settings put system system_locales de-DE; setprop sys.boot_completed 0; stop; sleep 2; start")
time.sleep(20)
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240)
time.sleep(20)
os.environ["TRIAL_SECOND"] = "6"
from trial_basic import *  # noqa: F403,E402
import trial_basic as first  # noqa: E402

GBOARD = "com.google.android.inputmethod.latin"
SECURE = "android.permission.WRITE_SECURE_SETTINGS"
ids = {}


def state(tag):
    time.sleep(3)
    say(f"{tag}: chosen {shell('settings get secure default_input_method').strip()}; enabled {shell('settings get secure enabled_input_methods').strip()}; "
        f"subtype {shell('settings get secure selected_input_method_subtype').strip()}; "
        f"works with {''.join(re.findall(r'mCurMethodId=(\S+)|mSelectedMethodId=(\S+)', shell('dumpsys input_method'))[0:1] and [''.join(it) for it in re.findall(r'mCurMethodId=(\S+)|mSelectedMethodId=(\S+)', shell('dumpsys input_method'))][0])}")
    say("   " + basic("imes"))


def field(tag, *extras):
    shell(f"am force-stop none; am start --activity-clear-task -n {APP}/.E2eFieldActivity {' '.join(extras)}")
    time.sleep(3)
    size = re.search(r"(\d+)x(\d+)", shell("wm size").splitlines()[-1])
    node = next((n for n in nodes() if n["y"] < int(size[2]) // 2 and n["package"] == APP), None)
    if node:
        finger(node["x"], node["y"])
    time.sleep(4)
    raw = subprocess.run(["adb", "exec-out", "screencap"], stdout=subprocess.PIPE, timeout=60).stdout
    wide, high = int.from_bytes(raw[:4], "little"), int.from_bytes(raw[4:8], "little")
    dots = raw[len(raw) - wide * high * 4:]
    # What Android claims is not enough: a keyboard without keys counts as shown too. Keys change the colour many times.
    lines = [[dots[(y * wide + x) * 4:(y * wide + x) * 4 + 3] for x in range(0, wide, 4)] for y in range(high * 7 // 10, high * 9 // 10, 20)]
    edges = max(sum(a != b for a, b in zip(line, line[1:])) for line in lines)
    drawn = edges > 30
    say(f"claimed {'mInputShown=true' in shell('dumpsys input_method')}, edges {edges}")
    keys = [n["desc"] or n["text"] for n in nodes() if n["package"] != APP and (n["desc"] or n["text"])]
    result(f"{tag}: a keyboard is there", drawn, " ".join(keys)[:380])
    picture(tag.replace(" ", "-")[:50])
    shell("input keyevent HOME")


def start(plain=True):
    return ["--ez", "plain", "true"] if plain else []


@step("Installed")
def _():
    result("installed", until(lambda: all(it in shell("pm list packages") for it in first.APPS), 1200), basic("updates"))
    say("language of Android: " + shell("getprop persist.sys.locale").strip() + " " + shell("dumpsys activity | grep -m1 -oE 'mGlobalConfiguration.*' | cut -c1-160").strip())
    for line in shell("ime list -a -s").split():
        ids[line.split("/")[0]] = line
    say(str(ids))
    say("a keyboard is plugged into the emulator, as Android sees it: " + shell("settings get secure show_ime_with_hard_keyboard").strip())
    shell("settings put secure show_ime_with_hard_keyboard 1")
    state("at first")
    field("gboard", *start())
    say("icons on the start screen: " + shell("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER helium314.keyboard | tail -3"))


for name in ("helium314.keyboard",):
    short = name.split(".")[1] if name.startswith("org") else "heliboard"

    @step(f"{short}: only as device owner, as after a QR code")
    def _(name=name, short=short):
        shell(f"pm revoke {APP} {SECURE}")
        shell(f"ime disable {ids[name]}; ime set {ids[GBOARD]}")
        state("before")
        say("chosen by the device owner: " + basic("secure", "default_input_method", value=ids[name]))
        state("after")
        field(f"{short} chosen, not enabled", *start())
        say("enabled by the device owner: " + basic("secure", "enabled_input_methods", value=ids[name]))
        say("written without the right: " + basic("write", "enabled_input_methods", value=ids[name]))
        say("only this one permitted: " + basic("permit", name))
        state("permitted")
        say("Google's hidden: " + basic("hide", GBOARD))
        state("hidden")
        say("chosen once more: " + basic("secure", "default_input_method", value=ids[name]))
        state("hidden and chosen")
        field(f"{short} alone, owner only", *start())
        say("Google's back: " + basic("hide", GBOARD, on=False) + " " + basic("permit"))
        state("back")

    @step(f"{short}: with the right that USB gives")
    def _(name=name, short=short):
        shell(f"pm grant {APP} {SECURE}")
        shell(f"ime enable {ids[GBOARD]}; ime set {ids[GBOARD]}; ime disable {ids[name]}")
        say("enabled: " + basic("write", "enabled_input_methods", value=f"{ids[GBOARD]}:{ids[name]}"))
        say("chosen: " + basic("secure", "default_input_method", value=ids[name]))
        state("after")
        field(f"{short} usb", *start())
        say("Google's hidden: " + basic("hide", GBOARD))
        state("alone")
        field(f"{short} usb alone", *start())
        field(f"{short} usb password", *start(False))

    @step(f"{short}: what a reset leaves")
    def _(name=name, short=short):
        say("emptied: " + basic("clear", name))
        state("emptied")
        field(f"{short} emptied", *start())
        reset()
        state("after our reset")
        field(f"{short} reset", *start())

    @step(f"{short}: as on a phone")
    def _(name=name, short=short):
        shell("wm size 1080x2340; wm density 420")
        time.sleep(4)
        field(f"{short} phone", *start())
        shell("wm size reset; wm density reset")
        time.sleep(4)

    @step(f"{short}: after a restart")
    def _(name=name, short=short):
        subprocess.run(["adb", "reboot"], timeout=60, check=False)
        time.sleep(20)
        adb("wait-for-device")
        until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240)
        adb("root")
        time.sleep(3)
        adb("wait-for-device")
        until(lambda: '"resetting":false' in hook("state"), 120)
        time.sleep(15)
        state("restarted")
        field(f"{short} restarted", *start())
        say("Google's back: " + basic("hide", GBOARD, on=False))
        shell(f"ime enable {ids[GBOARD]}; ime set {ids[GBOARD]}")


the_end()
