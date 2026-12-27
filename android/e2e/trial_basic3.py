#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: a recorder without a question, in German, and music from the file app."""
import os
os.environ["TRIAL_SECOND"] = "3"
from trial_basic import *  # noqa: F403,E402
import trial_basic as first

GALLERY, RECORDER, MUSIC, DOCS = F + "gallery", F + "voicerecorder", F + "musicplayer", F + "documents"
OTHERS = ["com.mudlej.mjgallery", "deckers.thibault.aves.libre", "com.dimowner.audiorecorder", "io.github.leonidius20.recorder.lite"]


def run(name):
    shell(f"am force-stop {name}")
    shell("input keyevent HOME")
    time.sleep(1)
    launcher = [it for it in shell(f"cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER {name}").splitlines() if "/" in it]
    said = shell(f"am start -n {launcher[-1]}") if launcher else "no launcher"
    time.sleep(6)
    say(f"{name}: {front()}; {shown(30)}" + (f"; {said.strip()[-150:]}" if "rror" in said or not launcher else ""))


def pdf():
    """One page with a text, with a right table of contents."""
    parts = [b"<</Type/Catalog/Pages 2 0 R>>", b"<</Type/Pages/Kids[3 0 R]/Count 1>>",
             b"<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Contents 4 0 R/Resources<</Font<</F1 5 0 R>>>>>>",
             b"<</Length 52>>\nstream\nBT /F1 36 Tf 80 700 Td (Arbeitsblatt Physik 9) Tj ET \nendstream",
             b"<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>"]
    out, places = b"%PDF-1.4\n", []
    for number, part in enumerate(parts, 1):
        places.append(len(out))
        out += b"%d 0 obj\n%s\nendobj\n" % (number, part)
    start = len(out)
    out += b"xref\n0 6\n0000000000 65535 f \n" + b"".join(b"%010d 00000 n \n" % it for it in places)
    out += b"trailer<</Size 6/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF\n" % start
    (work / "blatt.pdf").write_bytes(out)
    adb("push", work / "blatt.pdf", f"{MEDIA}/blatt.pdf")
    shell(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{MEDIA}/blatt.pdf")


def crashes(tag):
    say(f"{tag}: " + shell("logcat -d -b crash -v brief | tail -25")[-1800:])
    shell("logcat -b crash -c")


@step("All there")
def _():
    result("installed", until(lambda: all(it in shell("pm list packages") for it in first.APPS), 1500), basic("updates"))
    for name in first.APPS:
        basic("grant", name)


@step("After a reset, rights given")
def _():
    reset()
    for name in first.APPS:
        if int(shell("getprop ro.build.version.sdk")) >= 33:
            shell(f"cmd locale set-app-locales {name} --locales de-DE")
        run(name)
        picture("start-" + name.replace(".", "-"))


@step("The recorder of Fossify, all the way")
def _():
    run(RECORDER)
    press("OK")
    time.sleep(3)
    tap("Music", "text")
    press("OK")
    time.sleep(3)
    say(f"then: {front()}; {shown(30)}")
    picture("recorder-then")
    for names in (("USE THIS FOLDER", "Use this folder", "DIESEN ORDNER VERWENDEN", "Diesen Ordner verwenden"), ("ALLOW", "Allow", "ZULASSEN", "Zulassen")):
        press(*names)
        time.sleep(2)
    say(f"at last: {front()}; {shown(30)}")
    picture("recorder-last")


def from_files(name, tag):
    shell("logcat -b crash -c")
    shell("am force-stop com.google.android.documentsui")
    shell("am start -a android.intent.action.VIEW -t vnd.android.document/root -d content://com.android.providers.downloads.documents/root/downloads")
    time.sleep(4)
    tap(re.escape(name), "text")
    time.sleep(6)
    say(f"{tag}: {front()}; {shown(20)}")
    picture("music-" + tag)
    crash = shell("logcat -d -b crash -v brief | head -4")
    if "FATAL" in crash:
        say(crash)


@step("Music from the file app")
def _():
    for name in ("org.fossify.musicplayer", "org.fossify.gallery", "org.oxycblt.auxio", "org.akanework.gramophone", "xyz.mordorx.sicmu", "org.videolan.vlc"):
        reset()
        files()
        for other in first.APPS:
            basic("unprefer", other)
        said = basic("prefer", name, action="android.intent.action.VIEW", type="audio/mpeg", data=uri("ton.mp3"), filter="audio/*", schemes="content,file")
        short = name.split(".")[-1]
        say(f"{name}: {said}")
        if said.startswith("nothing"):
            continue
        for number in (1, 2):
            from_files("ton.mp3", f"{short}-{number}")
    reset()
    files()
    basic("prefer", MUSIC, action="android.intent.action.VIEW", type="audio/mpeg", data=uri("ton.mp3"), filter="audio/*", schemes="content,file")
    run(MUSIC)
    from_files("ton.mp3", "musicplayer-after-its-start")


the_end()
