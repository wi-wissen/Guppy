#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: "basic_apps": true with the real apps from F-Droid."""
import os
os.environ["TRIAL_SECOND"] = "5"
from trial_basic import *  # noqa: F403,E402

BASIC = [F + it for it in ("gallery", "documents", "camera", "clock", "calendar", "math", "notes")] + ["org.akanework.gramophone"]
TWINS = ["com.google.android.apps.photos", "com.android.gallery3d", "com.google.android.apps.youtube.music", "com.android.music",
         "com.google.android.deskclock", "com.android.deskclock", "com.google.android.calendar", "com.android.calendar",
         "com.google.android.calculator", "com.android.calculator2", "com.google.android.keep"]


def there(names):
    all_ = shell("pm list packages").replace("package:", "").split()
    return [it for it in names if it in all_]


every = shell("pm list packages -u").replace("package:", "").split()  # also those that are hidden by now
twins = [it for it in TWINS if it in every]


def run(name):
    shell(f"am force-stop {name}")
    shell("input keyevent HOME")
    time.sleep(1)
    launcher = [it for it in shell(f"cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER {name}").splitlines() if "/" in it]
    shell(f"am start -n {launcher[-1]}") if launcher else None
    time.sleep(6)


def start_all(tag):
    for name in BASIC:
        run(name)
        words = shown(25)
        result(f"{tag}: {name} starts without a question", name in front() and not re.search(r"(?i)\ballow|don.t allow|donat|welcome|what.s new", words), f"{front()}; {words}")
        picture(f"{tag}-{name.split('.')[-1]}")


def open_all(tag):
    files()
    for type_, name, ours in (("image/jpeg", "bild.jpg", F + "gallery"), ("image/png", "bild.png", F + "gallery"), ("video/mp4", "film.mp4", F + "gallery"),
                              ("audio/mpeg", "ton.mp3", "org.akanework.gramophone"), ("application/pdf", "blatt.pdf", F + "documents")):
        shell("input keyevent HOME")
        time.sleep(1)
        shell(f"am start -a android.intent.action.VIEW -d {uri(name)} -t {type_} --grant-read-uri-permission")
        time.sleep(5)
        result(f"{tag}: {name} opens in {ours}", ours in front(), f"{front()}; {shown(14)}")
    for action, ours in (("android.intent.action.SET_ALARM", F + "clock"), ("android.intent.action.SET_TIMER", F + "clock"), ("android.media.action.IMAGE_CAPTURE", F + "camera"),
                         ("android.media.action.VIDEO_CAPTURE", F + "camera"), ("android.media.action.STILL_IMAGE_CAMERA", F + "camera")):
        shell("input keyevent HOME")
        time.sleep(1)
        shell(f"am start -a {action}")
        time.sleep(4)
        result(f"{tag}: {action} opens in {ours}", ours in front(), f"{front()}; {shown(14)}")


@step("All there")
def _():
    say("twins on this Android: " + ", ".join(twins))
    result("installed", until(lambda: len(there(BASIC)) == 8, 1500), basic("updates"))
    say(shell("logcat -d -v time -s Guppy:* | tail -20"))
    result("twins hidden", until(lambda: not there(twins), 60), there(twins))


@step("At once")
def _():
    start_all("first")
    open_all("first")


@step("After a reset")
def _():
    reset()
    result("twins still hidden", not there(twins), there(twins))
    start_all("reset")
    open_all("reset")
    for name in BASIC:
        held = shell(f"dumpsys package {name} | grep -E 'android.permission.[A-Z_]+: granted='")
        say(f"{name}: " + ", ".join(sorted({f"{a}={b}" for a, b in re.findall(r"permission\.([A-Z_]+): granted=(\w+)", held)})))


@step("Kiosks")
def _():
    calculator = [it for it in twins if "calculator" in it]
    clock = [it for it in twins if "clock" in it]
    hook("kiosk", "--es", "package", F + "notes", "--ei", "minutes", "10")
    time.sleep(3)
    run(F + "math")
    result("our calculator does not open in a kiosk without it", F + "math" not in front(), front())
    picture("kiosk-notes")
    if calculator or clock:
        named = (calculator or clock)[0]
        say(hook("kiosk", "--es", "package", named, "--ei", "minutes", "10"))
        result("a kiosk brings back the app it names", until(lambda: there([named]), 20), there(twins))
        run(named)
        result("and it opens", named in front(), front())
        picture("kiosk-twin")
        hook("kiosk_end")
        result("afterwards it is hidden again", until(lambda: not there([named]), 40), there(twins))


the_end()
