#!/usr/bin/env python3
"""Trial, not for main: a song opened by touch in Android's file app, with Fossify's player from Guppy's list."""
import base64, math, os, pathlib, re, struct, subprocess, sys, tempfile, time, wave
from tablet import APP, adb, check, end, find, on_top, reset_done, said, set_up, shell, shot, state, until
MUSIC = "org.fossify.musicplayer"
folder = pathlib.Path(tempfile.mkdtemp())


def finger(x, y):
    for down in (1, 0):
        adb("emu", "event", "mouse", str(x), str(y), "0", str(down))
        time.sleep(0.1)


def picture(name):
    shell(f"screencap -p /sdcard/{name}.png")
    adb("pull", f"/sdcard/{name}.png", str(folder / f"{name}.png"))
    subprocess.run(["cwebp", "-quiet", "-q", "40", "-resize", "960", "0", str(folder / f"{name}.png"), "-o", str(folder / f"{name}.webp")])
    data = base64.b64encode((folder / f"{name}.webp").read_bytes()).decode()
    for part in range(0, len(data), 8000):
        print(f"IMG {name} {part // 8000} {data[part:part + 8000]}", flush=True)


set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"},
        "android.json": {"version": 1, "apps": [{"package": MUSIC, "source": "fdroid"}]}}, os.environ["GUPPY_APK"], standard=True)
until(lambda: f"package:{MUSIC}" in shell("pm list packages").split(), 240)
time.sleep(30)
until(reset_done, 180)
until(lambda: state().get("finished"), 60)
song = folder / "song.wav"
with wave.open(str(song), "wb") as file:
    file.setnchannels(1); file.setsampwidth(2); file.setframerate(8000)
    file.writeframes(b"".join(struct.pack("<h", int(8000 * math.sin(n / 3))) for n in range(8000 * 60)))
adb("push", str(song), "/sdcard/Music/song.wav")
shell("content call --uri content://media --method scan_volume --arg external_primary")
time.sleep(5)
print(shell("content query --uri content://media/external/audio/media --projection _id:title:mime_type:_data"), flush=True)
print(shell(f"cmd package query-activities --brief -a android.intent.action.VIEW -t audio/x-wav -d content://x/y"), flush=True)
print(shell(f"dumpsys package {MUSIC} | grep -E 'granted=|versionName'"), flush=True)
subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=60", "-metadata", "title=Lied", "-metadata", "artist=Die Beispiele",
                "-metadata", "album=Probe", str(folder / "lied.mp3")], check=True)


def player():
    """As a person: opens the player, so that it looks for songs."""
    shell("input keyevent HOME")
    shell(f"monkey -p {MUSIC} -c android.intent.category.LAUNCHER 1")
    time.sleep(10)


WAYS = [("wav never opened", "song.wav", False), ("wav opened before", "song.wav", True), ("mp3 opened before the file came", "lied.mp3", False),
        ("mp3 opened after", "lied.mp3", True)]
for turn, (tag, file_name, first) in enumerate(WAYS):
    print(f"== turn {turn} {tag}", flush=True)
    if turn == 2:
        adb("push", str(folder / "lied.mp3"), "/sdcard/Music/lied.mp3")
        shell("content call --uri content://media --method scan_volume --arg external_primary")
        time.sleep(5)
    shell(f"am force-stop {MUSIC}")
    if first:
        player()
        picture(f"t{turn}-player")
    shell("am force-stop com.google.android.documentsui; input keyevent HOME; logcat -c")
    shell("am start -a android.intent.action.VIEW -t vnd.android.document/root -d content://com.android.externalstorage.documents/root/primary")
    for name in ("Music", file_name):
        time.sleep(5)
        place = find(name)
        print(name, place, flush=True)
        if place:
            finger(place.x, place.y)
    for wait in (1, 3, 8):
        time.sleep(wait)
        print(wait, shell("dumpsys activity activities | grep -m1 ResumedActivity").strip()[-90:], re.findall(r"state=PlaybackState \{state=\w+", shell("dumpsys media_session")), flush=True)
        picture(f"t{turn}-{wait}")
    print(shell("logcat -d -v time | grep -iE 'START u0|musicplayer|Toast|playlist' | grep -v 'Skipping' | tail -25 | cut -c1-330"), flush=True)
    print(shell("logcat -d -b crash -v brief | tail -30"), flush=True)

print("== in the player itself", flush=True)
player()
for name in ("Tracks", "Lied"):
    place = find(name)
    print(name, bool(place), flush=True)
    if place:
        shell(f"input tap {place.x} {place.y}")
    time.sleep(4)
    picture(f"own-{name}")
print(re.findall(r"state=PlaybackState \{state=\w+", shell("dumpsys media_session")), said(), flush=True)
