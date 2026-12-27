#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: Fossify's music player as on somebody's own phone, without Guppy. The emulator plays into
a null sink of PulseAudio, and what arrives there is measured: sound, not only a page that claims to play."""
import array
import sys
from trial_lib import *  # noqa: F403

PLAYER = "org.fossify.musicplayer"
DOWNLOAD, MUSIC = "/sdcard/Download", "/sdcard/Music"
api = 0


def loudness(seconds=3):
    """0 is silence."""
    if os.environ.get("TRIAL_SOUND") != "on":
        return -1
    raw = subprocess.run(["timeout", str(seconds), "parec", "-d", "trial.monitor", "--format=s16le", "--rate=44100", "--channels=2"], stdout=subprocess.PIPE).stdout
    samples = array.array("h", raw[:len(raw) // 2 * 2])
    return round((sum(it * it for it in samples) / max(len(samples), 1)) ** 0.5)


def playing():
    text = shell("dumpsys media_session")
    states = re.findall(r"package=(\S+)|state=PlaybackState \{state=(\w+(?:\(\d\))?)", text)
    who, found = "?", []
    for name, state in states:
        if name:
            who = name
        else:
            found.append(f"{who}={state}")
    return found


def songs():
    """One without a word about itself, as the trial before had, and three as they come from a shop."""
    def make(path, tone, *tags):
        meta = sum((["-metadata", it] for it in tags), [])
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", f"sine=frequency={tone}:duration=60", "-f", "lavfi", "-i", f"sine=frequency={tone * 5 // 4}:duration=60",
                        "-filter_complex", "[0][1]amerge", "-ac", "2", "-ar", "44100", "-b:a", "192k", *meta, str(work / path)], check=True)
    make("ton.mp3", 440)
    for number, tone in enumerate((330, 392, 494), 1):
        make(f"lied{number}.mp3", tone, f"title=Lied {number}", "artist=Die Beispiele", "album=Probe", f"track={number}")


def put(name, folder):
    adb("push", work / name, f"{folder}/{name}")


def scan():
    shell("content call --uri content://media --method scan_volume --arg external_primary")
    time.sleep(4)
    say("in the store of media: " + re.sub(r"\s+", " ", shell("content query --uri content://media/external/audio/media --projection _id:title:artist:duration:relative_path:is_music")))


def rights():
    held = shell(f"dumpsys package {PLAYER} | grep -E 'READ_MEDIA_AUDIO|POST_NOTIFICATIONS|READ_EXTERNAL_STORAGE' | grep granted")
    return ", ".join(sorted({f"{a}={b}" for a, b in re.findall(r"permission\.(\w+): granted=(\w+)", held)}))


def grant(*names):
    for name in names:
        shell(f"pm grant {PLAYER} android.permission.{name}")


ALL = ("READ_MEDIA_AUDIO", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "POST_NOTIFICATIONS")


def allow():
    """What a person does who is asked."""
    asked = []
    for _ in range(4):
        there = [n for n in nodes() if n["id"] in ("permission_allow_button", "permission_allow_foreground_only_button")]
        if not there:
            break
        asked.append(shown(6))
        finger(there[0]["x"], there[0]["y"])
        time.sleep(2)
    return asked


def what_now(tag, crash_before=""):
    time.sleep(6)
    crash = shell("logcat -d -b crash -v threadtime")
    fatal = "FATAL" in crash
    good = result(tag, not fatal and any(PLAYER in it and "PLAYING" in it.upper() or PLAYER in it and "=3" in it for it in playing()) and loudness() != 0,
                  f"{front()}; {playing()}; loud {loudness()}; {rights()}; {shown(18)}")
    picture(tag.replace(" ", "-").replace(",", "")[:50])
    if fatal:
        say(crash[:3500])
        say(shell(f"logcat -d -v threadtime | grep -E 'musicplayer|MediaSession|MediaController|ExoPlayer|AudioTrack|MediaLibraryService|ForegroundService' | tail -40 | cut -c1-260"))
    shell("logcat -b crash -c")
    shell("logcat -c")
    return good


def from_files(name, app="downloads"):
    shell("am force-stop com.google.android.documentsui; am force-stop com.android.documentsui")
    shell("logcat -b crash -c")
    where = {"downloads": "content://com.android.providers.downloads.documents/root/downloads",
             "tablet": "content://com.android.externalstorage.documents/root/primary"}[app]
    shell(f"am start -a android.intent.action.VIEW -t vnd.android.document/root -d {where}")
    time.sleep(4)
    if app == "tablet":
        tap("Music", "text")
        time.sleep(2)
    tap(re.escape(name), "text")
    time.sleep(1)
    chooser = [n["text"] for n in nodes() if n["text"] in ("Just once", "Always", "Music Player")]
    if chooser:     # "open with", as on a phone with more than one player
        say(f"asked: {chooser}")
        for names in (("Music Player",), ("Just once",)):
            try:
                press(*names)
            except LookupError:
                pass


def fresh(*granted):
    """As after an installation or a reset of ours: the app has no data."""
    shell(f"am force-stop {PLAYER}; pm clear {PLAYER}")
    grant(*granted)
    time.sleep(1)


def install(source, *how):
    adb("uninstall", PLAYER)
    said = adb("install", *how, source, timeout=180).strip()[-200:]
    say(f"{source.name} {' '.join(how)}: {said}; " + shell(f"dumpsys package {PLAYER} | grep -E 'versionName|primaryCpuAbi'").strip())
    return "Success" in said


def load(url, name):
    path = work / name
    subprocess.run(["curl", "-sSfL", "-o", str(path), url], check=False)
    return path if path.exists() else None


adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
api = int(shell("getprop ro.build.version.sdk").strip())
shell("svc power stayon true; input keyevent WAKEUP; wm dismiss-keyguard; cmd media_session volume --stream 3 --set 12; pm disable-user --user 0 com.google.android.apps.youtube.music")
current = load("https://f-droid.org/repo/org.fossify.musicplayer_19.apk", "fdroid-1.8.6.apk")
before = load("https://f-droid.org/repo/org.fossify.musicplayer_18.apk", "fdroid-1.8.5.apk")


@step("The sound of the emulator")
def _():
    songs()
    say(f"nothing plays: {loudness()}")
    say(shell("dumpsys media.audio_flinger | grep -iE 'Output thread|Standby|sample rate' | head -6"))


@step("As on a phone: installed, opened, allowed by a tap, then a file")
def _():
    install(current)
    for name in ("lied1.mp3", "lied2.mp3", "lied3.mp3"):
        put(name, MUSIC)
    put("lied1.mp3", DOWNLOAD)
    put("ton.mp3", DOWNLOAD)
    scan()
    shell(f"monkey -p {PLAYER} -c android.intent.category.LAUNCHER 1")
    time.sleep(6)
    say("asked: " + str(allow()))
    time.sleep(3)
    say(f"the app: {front()}; {rights()}; {shown(30)}")
    picture("phone-library")
    try:
        tap("Lied 2", "text")
        what_now("phone, a song of the library")
    except LookupError as error:
        say(str(error)[:300])
    shell("input keyevent HOME")
    for name, app in (("lied1.mp3", "downloads"), ("ton.mp3", "downloads"), ("lied3.mp3", "tablet")):
        from_files(name, app)
        what_now(f"phone, {name} from {app}")
        shell("input keyevent BACK")


@step("Never opened before, nothing allowed")
def _():
    fresh()
    from_files("lied1.mp3")
    time.sleep(3)
    say(f"asked: {allow()}")
    what_now("never opened, asked itself")
    from_files("lied1.mp3")
    what_now("and once more")


def library(*names):
    shell(f"rm -f {MUSIC}/*.mp3 {DOWNLOAD}/*.mp3")
    scan()
    for name in names:
        put(name, DOWNLOAD if name in ("ton.mp3", "lied1.mp3") else MUSIC)
    scan()


@step("Never opened before, everything allowed, several songs")
def _():
    library("lied1.mp3", "lied2.mp3", "lied3.mp3", "ton.mp3")
    for turn in range(3):
        fresh(*ALL)
        from_files("lied1.mp3")
        what_now(f"several songs, first tap {turn}")
        from_files("ton.mp3")
        what_now(f"several songs, second tap {turn}")


@step("Never opened before, everything allowed, one song only")
def _():
    library("ton.mp3")
    for turn in range(3):
        fresh(*ALL)
        from_files("ton.mp3")
        what_now(f"one song, first tap {turn}")
        from_files("ton.mp3")
        what_now(f"one song, second tap {turn}")


@step("Everything but the notifications")
def _():
    if api < 33:
        return say("this Android has no such right")
    library("lied1.mp3", "lied2.mp3", "ton.mp3")
    fresh("READ_MEDIA_AUDIO")
    from_files("lied1.mp3")
    what_now("without notifications")


@step("Opened once after the reset, then the file")
def _():
    library("ton.mp3")
    for turn in range(2):
        fresh(*ALL)
        shell(f"monkey -p {PLAYER} -c android.intent.category.LAUNCHER 1")
        time.sleep(6)
        say(f"asked: {allow()}")
        shell("input keyevent HOME")
        from_files("ton.mp3")
        what_now(f"one song, opened before {turn}")


@step("The version before, and the code for ARM")
def _():
    library("ton.mp3", "lied2.mp3")
    for source, how in ((before, ()), (current, ("--abi", "arm64-v8a"))):
        if source is None or not install(source, *how):
            continue
        for turn in range(2):
            fresh(*ALL)
            from_files("ton.mp3")
            what_now(f"{source.stem} {' '.join(how)} {turn}")


say("\n== The end")
