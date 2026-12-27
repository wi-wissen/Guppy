#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: what trial_basic.py left open. The questions of the gallery and the recorder after each
reset, other apps for these two, PDF and music from the file app, hidden twins after a reset."""
import os
os.environ["TRIAL_SECOND"] = "1"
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
        say(f"{name}: " + basic("grant", name))


@step("After a reset, rights given")
def _():
    reset()
    for name in first.APPS:
        run(name)
        picture("start-" + name.split(".")[-1 if "lite" not in name else -2] + ("-aves" if "aves" in name else ""))


@step("The recorder of Fossify, all the way")
def _():
    run(RECORDER)
    press("OK")
    time.sleep(3)
    say(f"after OK: {front()}; {shown(30)}")
    picture("recorder-folder")
    for names in (("USE THIS FOLDER", "Use this folder"), ("ALLOW", "Allow")):
        press(*names)
        time.sleep(2)
    say(f"then: {front()}; {shown(30)}")
    picture("recorder-ready")


@step("The gallery with a right only adb can give")
def _():
    for op in ("MANAGE_MEDIA", "MANAGE_EXTERNAL_STORAGE"):
        say(f"{op}: " + shell(f"appops set {GALLERY} {op} allow; appops get {GALLERY} {op}").strip())
        run(GALLERY)
        picture("gallery-" + op)
        reset()
        say(f"after the reset {op}: " + shell(f"appops get {GALLERY} {op}").strip())
        run(GALLERY)
        shell(f"appops set {GALLERY} {op} default")


@step("PDF, music and a picture from the file app")
def _():
    files()
    pdf()
    basic("prefer", DOCS, action="android.intent.action.VIEW", type="application/pdf", data=uri("blatt.pdf"), filter="application/pdf", schemes="content,file")
    basic("prefer", MUSIC, action="android.intent.action.VIEW", type="audio/mpeg", data=uri("ton.mp3"), filter="audio/*", schemes="content,file")
    basic("prefer", GALLERY, action="android.intent.action.VIEW", type="image/jpeg", data=uri("bild.jpg"), filter="image/*", schemes="content,file")
    shell("logcat -b crash -c")
    for name in ("blatt.pdf", "ton.mp3", "bild.jpg"):
        shell("am force-stop com.google.android.documentsui")
        shell("am start -a android.intent.action.VIEW -t vnd.android.document/root -d content://com.android.providers.downloads.documents/root/downloads")
        time.sleep(4)
        try:
            tap(re.escape(name), "text")
            time.sleep(6)
            say(f"{name}: {front()}; {shown(30)}")
            picture("from-files-" + name.replace(".", "-"))
            crashes(name)
        except LookupError as error:
            result(name, False, error)


@step("Hidden twins after a reset")
def _():
    twins = ["com.google.android.calendar", "com.google.android.deskclock", "com.google.android.apps.photos", "com.android.camera2"]
    for name in twins:
        basic("hide", name)
    reset()
    there = shell("pm list packages").replace("package:", "").split()
    result("still hidden", not [it for it in twins if it in there], [it for it in twins if it in there])
    say("the start screen offers: " + shown(40))
    for name in twins:
        basic("hide", name, on=False)


@step("Our gallery is missing")
def _():
    files()
    basic("hide", GALLERY)
    say("who opens a picture: " + basic("who", action="android.intent.action.VIEW", type="image/jpeg", data=uri("bild.jpg")))
    shell("input keyevent HOME")
    shell(f"am start -a android.intent.action.VIEW -d {uri('bild.jpg')} -t image/jpeg --grant-read-uri-permission")
    time.sleep(4)
    say(f"a picture now: {front()}; {shown(14)}")
    basic("hide", GALLERY, on=False)


the_end()
