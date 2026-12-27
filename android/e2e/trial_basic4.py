#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: a recording, also in a kiosk without files."""
import os
os.environ["TRIAL_SECOND"] = "4"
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


MEMOS, LITE = first.APPS[1:]


@step("All there")
def _():
    result("installed", until(lambda: all(it in shell("pm list packages") for it in first.APPS), 1500), basic("updates"))
    for name in first.APPS:
        basic("grant", name)
    reset()


def recordings():
    return shell("find /sdcard -type f \\( -name '*.m4a' -o -name '*.mp3' -o -name '*.wav' -o -name '*.ogg' -o -name '*.opus' -o -name '*.aac' -o -name '*.3gp' -o -name '*.amr' \\) -size +0 2>/dev/null").split("\n")


def buttons(tag):
    say(f"{tag}: {front()}; {shown(30)}")
    picture(tag)


def record(name, tag):
    before = set(recordings())
    run(name)
    for label in ("Record", "Aufnehmen", "Aufnahme"):
        node = find(label, "desc", 1)
        if node:
            break
    # The one farthest down is the button, not the tab.
    all_ = [n for n in nodes() if n["desc"] in ("Record", "Aufnehmen", "Aufnahme")]
    if not all_:
        say("no button to record: " + shown(30))
        return
    node = max(all_, key=lambda n: (n["y"], n["x"]))
    finger(node["x"], node["y"])
    time.sleep(6)
    buttons(f"{tag}-recording")
    for label in ("Stop", "Stop recording", "Done", "Save", "Stopp", "Fertig", "Speichern"):
        node = find(label, "text,desc", 1)
        if node:
            finger(node["x"], node["y"])
            say("tapped " + label)
            time.sleep(3)
            break
    else:
        node = max(all_, key=lambda n: (n["y"], n["x"]))
        finger(node["x"], node["y"])
        time.sleep(3)
    buttons(f"{tag}-stopped")
    result(f"{tag}: a file is there", set(recordings()) - before, sorted(set(recordings()) - before))


@step("Without a kiosk")
def _():
    for name, tag in ((MEMOS, "memos"), (LITE, "lite")):
        record(name, tag)


@step("In a kiosk without files")
def _():
    for name, tag in ((MEMOS, "memos-exam"), (LITE, "lite-exam")):
        hook("kiosk", "--es", "package", name, "--ei", "minutes", "10")
        time.sleep(3)
        record(name, tag)
    hook("kiosk", "--es", "package", RECORDER, "--ei", "minutes", "10")
    time.sleep(3)
    run(RECORDER)
    press("OK")
    time.sleep(3)
    tap("Music", "text")
    press("OK")
    time.sleep(3)
    buttons("fossify-exam")
    hook("kiosk_end")


the_end()
