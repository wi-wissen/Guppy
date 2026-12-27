#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: the same basic apps on every tablet (Fossify from F-Droid, loaded by Guppy itself).

    GUPPY_APK=… trial_basic.py       (a fresh emulator with internet, ffmpeg and ImageMagick installed)
"""
from trial_lib import *  # noqa: F403
import trial_lib

F = "org.fossify."
NAMES = ["gallery", "calendar", "clock", "math", "notes", "voicerecorder", "musicplayer", "camera", "documents"]
APPS = [F + it for it in NAMES]
SECOND = os.environ.get("TRIAL_SECOND")
if SECOND:
    APPS = [F + it for it in ("gallery", "voicerecorder", "musicplayer", "documents")] + [
        "com.mudlej.mjgallery", "deckers.thibault.aves.libre", "com.dimowner.audiorecorder", "io.github.leonidius20.recorder.lite"]
if SECOND == "6":
    APPS = ["org.fossify.keyboard", "helium314.keyboard"]
if SECOND == "4":
    APPS = [F + "voicerecorder", "io.github.acidefluorhydrique.voicememos", "io.github.leonidius20.recorder.lite"]
if SECOND == "3":
    APPS = [F + "voicerecorder", F + "musicplayer", F + "gallery", "io.github.acidefluorhydrique.voicememos", "de.singular.recorder", "app.soundtree",
            "io.github.leonidius20.recorder.lite", "org.oxycblt.auxio", "org.akanework.gramophone", "xyz.mordorx.sicmu", "org.videolan.vlc"]
MEDIA = "/sdcard/Download"
ASK = "ermissioncontroller"


def basic(op, package="", **more):
    extras = ["--es", "op", op, "--es", "package", package]
    for name, value in more.items():
        extras += ["--ez" if isinstance(value, bool) else "--es", name, str(value).lower() if isinstance(value, bool) else value]
    return hook("basic", *extras)


# android.json with the apps: what set_up() of the library does not know.
real_adb = trial_lib.adb


def set_up_with_apps():
    def patched(*args, **more):
        if args[:1] == ("shell",) and "setup/admin.json" in str(args[1]):
            data = {"version": 1, "apps": [{"package": it, "source": "fdroid"} for it in APPS]}
            if os.environ.get("TRIAL_SECOND") == "5":
                data = {"version": 1, "basic_apps": True}
            real_adb("shell", f"content write --uri content://{APP}.setup/android.json", input=json.dumps(data).encode())
        return real_adb(*args, **more)
    trial_lib.adb = patched
    set_up()
    trial_lib.adb = real_adb


def files():
    """One file of each kind, as a download."""
    for command in (
        "convert -size 800x600 gradient:orange-navy bild.jpg", "convert -size 800x600 gradient:navy-orange bild.png",
        "ffmpeg -loglevel error -y -f lavfi -i sine=440:d=20 ton.mp3",
        "ffmpeg -loglevel error -y -f lavfi -i testsrc=d=10:s=640x360 -pix_fmt yuv420p film.mp4",
        "convert -size 595x842 xc:white -pointsize 40 -annotate +80+120 Arbeitsblatt blatt.pdf || true",
    ):
        subprocess.run(command, shell=True, cwd=work, check=False)
    if not (work / "blatt.pdf").exists():    # ImageMagick may not write PDF
        (work / "blatt.pdf").write_bytes(b"%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n"
                                         b"3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]>>endobj\ntrailer<</Root 1 0 R>>\n")
    for name in ("bild.jpg", "bild.png", "ton.mp3", "film.mp4", "blatt.pdf"):
        if (work / name).exists():
            adb("push", work / name, f"{MEDIA}/{name}")
            shell(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{MEDIA}/{name}")
    time.sleep(3)


KINDS = {   # name: intent as another app sends it, and our app for it
    "picture": (["-a", "android.intent.action.VIEW"], "image/jpeg", "bild.jpg", "gallery", "image/*"),
    "video": (["-a", "android.intent.action.VIEW"], "video/mp4", "film.mp4", "gallery", "video/*"),
    "audio": (["-a", "android.intent.action.VIEW"], "audio/mpeg", "ton.mp3", "musicplayer", "audio/*"),
    "pdf": (["-a", "android.intent.action.VIEW"], "application/pdf", "blatt.pdf", "documents", "application/pdf"),
}
PLAIN = {   # without a file: action, our app
    "alarm": ("android.intent.action.SET_ALARM", "clock"),
    "photo": ("android.media.action.IMAGE_CAPTURE", "camera"),
    "film": ("android.media.action.VIDEO_CAPTURE", "camera"),
    "camera": ("android.media.action.STILL_IMAGE_CAMERA", "camera"),
    "record": ("android.provider.MediaStore.RECORD_SOUND", "voicerecorder"),
}


def uri(name):
    """The address of a file in Android's list of media, as another app hands it on."""
    found = re.search(r"_id=(\d+)", shell(f"content query --uri content://media/external/file --projection _id --where \"_display_name='{name}'\""))
    return f"content://media/external/file/{found[1]}" if found else f"file://{MEDIA}/{name}"


def opens(tag):
    """What comes up for each kind of file and for the other questions."""
    for kind, (start, type_, name, ours, _) in KINDS.items():
        shell("input keyevent HOME")
        time.sleep(1)
        address = uri(name)
        shell(f"am start {' '.join(start)} -d {address} -t {type_} --grant-read-uri-permission")
        time.sleep(5)
        now = front()
        result(f"{tag}: {kind} opens in {ours}", F + ours in now, f"{now}; {shown(14)}")
        picture(f"{tag}-{kind}")
    for kind, (action, ours) in PLAIN.items():
        shell("input keyevent HOME")
        time.sleep(1)
        said = shell(f"am start -a {action}")
        time.sleep(4)
        now = front()
        result(f"{tag}: {kind} opens in {ours}", F + ours in now, f"{now}; {said.strip()[-120:] if 'rror' in said else shown(10)}")


def launch(name):
    shell(f"am force-stop {F}{name}")
    shell(f"monkey -p {F}{name} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
    time.sleep(6)
    return front()


def starts(tag, pictures=True):
    for name in NAMES:
        now = launch(name)
        words = shown(25)
        result(f"{tag}: {name} starts without a question", F + name in now and not re.search(r"(?i)allow|don.t allow|donat|support us|welcome|what.s new|rate", words), f"{now}; {words}")
        if pictures:
            picture(f"{tag}-{name}")
    shell("input keyevent HOME")


def reset():
    shell("input keyevent HOME")
    hook("reset")
    time.sleep(5)
    until(lambda: '"resetting":false' in hook("state"), 180)
    time.sleep(3)
    say("reset failures: " + (re.search(r'"reset_failures":\[.*?\]', hook("state")) or ["?"])[0])


api = 0
set_up_with_apps()
api = int(shell("getprop ro.build.version.sdk").strip())


def main():
    @step("Guppy loads them from F-Droid")
    def _():
        begun = time.monotonic()
        def there():
            found = shell("pm list packages org.fossify")
            return all(it in found for it in APPS)
        until(there, 1500)
        say(shell("logcat -d -v time -s Guppy:* | grep -v GuppyE2e | tail -30"))
        say(basic("updates"))
        say(f"{time.monotonic() - begun:.0f} s after the setup")
        if not result("all installed", there(), shell("pm list packages org.fossify").split()):
            say(shell("curl -sI https://f-droid.org/api/v1/packages/org.fossify.math | head -3; ping -c1 f-droid.org | head -2"))
            the_end()
            raise SystemExit(1)
        say("on this Android: " + ", ".join(sorted(it[8:] for it in shell("pm list packages -s").split() if re.search(
            r"photos|gallery|calendar|clock|calculator|notes|keep|recorder|music|camera|chrome|docs|pdf|contacts|dialer|video|tv", it))))


    @step("Who answers without us")
    def _():
        files()
        for kind, (_, type_, name, _, _) in KINDS.items():
            say(f"{kind}: " + basic("who", action="android.intent.action.VIEW", type=type_, data=uri(name)))
        for kind, (action, _) in PLAIN.items():
            say(f"{kind}: " + basic("who", action=action))
        say("pick a picture: " + basic("who", action="android.intent.action.PICK", type="image/*"))
        say("get a picture: " + basic("who", action="android.intent.action.GET_CONTENT", type="image/*"))
        opens("before")


    @step("First start, nothing prepared")
    def _():
        starts("first")


    @step("Rights beforehand")
    def _():
        for name in APPS:
            say(f"{name}: " + basic("grant", name))
        reset()
        for name in APPS:
            held = shell(f"dumpsys package {name} | grep -E 'android.permission.[A-Z_]+: granted='")
            say(f"after the reset {name}: " + ", ".join(f"{a}={b}" for a, b in re.findall(r"permission\.([A-Z_]+): granted=(\w+)", held) if a in held)[:600])
        starts("granted")


    @step("Our apps as the default")
    def _():
        for kind, (_, type_, name, ours, filter_) in KINDS.items():
            say(f"{kind}: " + basic("prefer", F + ours, action="android.intent.action.VIEW", type=type_, data=uri(name), filter=filter_, schemes="content,file"))
        for kind, (action, ours) in PLAIN.items():
            say(f"{kind}: " + basic("prefer", F + ours, action=action))
        opens("default")
        reset()
        files()
        opens("after-reset")


    @step("Dark and light with the tablet")
    def _():
        for mode in ("yes", "no"):
            shell(f"cmd uimode night {mode}")
            time.sleep(2)
            for name in ("calendar", "math", "clock"):
                launch(name)
                picture(f"night-{mode}-{name}")


    @step("German")
    def _():
        if api < 33:
            say("Android 11 cannot set a language for one app")
            return
        for name in NAMES:
            shell(f"cmd locale set-app-locales {F}{name} --locales de-DE")
        for name in NAMES:
            launch(name)
            say(f"{name}: {shown(25)}")
            picture(f"de-{name}")


    @step("Settings and links out of the apps")
    def _():
        for name in ("calendar", "gallery", "notes"):
            launch(name)
            found = find("More options|Weitere Optionen", "desc", 4)
            if found:
                finger(found["x"], found["y"])
                time.sleep(2)
                say(f"menu of {name}: {shown(40)}")
                picture(f"menu-{name}")
                about = find("About|Über|Info", "text", 2)
                if about:
                    finger(about["x"], about["y"])
                    time.sleep(3)
                    say(f"about {name}: {front()}; {shown(40)}")
                    picture(f"about-{name}")


    @step("The maker's twins hidden")
    def _():
        twins = [it for it in ("com.google.android.calendar", "com.google.android.deskclock", "com.google.android.apps.photos", "com.android.camera2",
                               "com.android.calendar", "com.android.deskclock", "com.android.gallery3d", "com.android.music", "com.google.android.apps.youtube.music",
                               "com.android.quicksearchbox") if it in shell("pm list packages").replace("package:", "").split()]
        for name in twins:
            say(f"hide {name}: " + basic("hide", name))
        opens("alone")
        say("photo without the maker's camera: " + basic("who", action="android.media.action.IMAGE_CAPTURE"))
        for name in twins:
            basic("hide", name, on=False)
        there = shell("pm list packages").replace("package:", "").split()
        result("back again", all(it in there for it in twins), twins)


    @step("Our app is gone")
    def _():
        basic("prefer", F + "math", action="android.intent.action.VIEW", type="image/jpeg", filter="image/*")
        shell(f"pm uninstall {F}gallery")
        result("removed", F + "gallery" not in shell("pm list packages"))
        shell("input keyevent HOME")
        said = shell(f"am start -a android.intent.action.VIEW -d {uri('bild.jpg')} -t image/jpeg --grant-read-uri-permission")
        time.sleep(4)
        say(f"a picture now: {front()}; {said.strip()[-200:]}; {shown(14)}")
        picture("gone-picture")


    the_end()


if not SECOND:
    main()
