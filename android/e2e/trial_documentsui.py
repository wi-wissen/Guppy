#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: the drives of "Meine Dateien" in Android's own file app (DocumentsUI).

    GUPPY_APK=… trial_documentsui.py       (a fresh emulator, Samba installed, sudo)
"""
from trial_lib import *  # noqa: F403

samba()
set_up()

say("\n== Which app")
say("api " + shell("getprop ro.build.version.sdk").strip())
say("documentsui packages: " + shell("pm list packages documentsui").strip().replace("\n", " "))
for name in ("com.android.documentsui", "com.google.android.documentsui"):
    say(name + " " + " ".join(re.findall(r"versionName=\S+|enabled=\d|suspended=\w+", shell(f"dumpsys package {name}"))[:4]))
say("start screen offers: " + hook("start_apps"))
say("sign-in " + sign_in())
for kind in ("root", "browse", "folder", "local"):
    say(f"{kind}: " + hook("file_app", "--es", "how", kind, "--ez", "start", "false"))


@step("Opens at the right drive")
def _():
    for how in ("root", "browse", "folder"):
        shell("input keyevent HOME")
        time.sleep(1)
        say(f"{how}: {view(how)}; in front: {front()}")
        words = shown()
        result(f"{how}: shows the files of the own folder", "Aufsatz" in words, words)
        picture(f"open-{how}")
    view("root", 1)
    words = shown()
    result("root: the second drive", "Arbeitsblatt" in words, words)


@step("The drawer: drives beside the tablet's storage")
def _():
    view()
    tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    words = shown()
    result("both drives and the tablet's storage", all(it in words for it in ("Eigener Ordner", "Schule", "Downloads")), words)
    picture("drawer")
    back()


@step("Menus")
def _():
    view()
    say("menu of a folder: " + more())
    picture("menu-folder")
    back()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    say("toolbar for a file: " + shown(40))
    say("menu of a file: " + more())
    picture("menu-file")
    back(2)


@step("New folder")
def _():
    view()
    more()
    tap("New folder")
    shell("input text Chemie")
    time.sleep(1)
    tap("OK|Create|Save")
    result("a new folder on the drive", until(lambda: "Chemie" in files_in(share), 15), files_in(share))


@step("Rename")
def _():
    view()
    tap(r"Zweites(\.txt)?", "text", hold=True)
    more()
    tap("Rename")
    shell("input keyevent KEYCODE_MOVE_HOME; input text Neu")
    time.sleep(1)
    picture("rename")
    tap("OK|Rename|Save")
    result("renamed on the drive", until(lambda: any(it.startswith("Neu") for it in files_in(share)), 15), files_in(share))


def to(entry, folder):
    """In the picker for the destination."""
    say("destination: " + shown(40))
    tap(folder)
    picture("destination-" + entry)
    tap("COPY|Copy|MOVE|Move|Copy here|Move here|SELECT|Select|USE THIS FOLDER|Use this folder")


@step("Copy")
def _():
    view()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    more()
    tap("Copy to.*")
    to("copy", "Physik")
    result("copied on the drive", until(lambda: "Aufsatz.txt" in files_in(share / "Physik"), 30), files_in(share / "Physik"))
    result("with its contents", until(lambda: content(share / "Physik/Aufsatz.txt") == "vom Laptop\n", 20), content(share / "Physik/Aufsatz.txt"))


@step("Move")
def _():
    view()
    tap(r"Drittes(\.txt)?", "text", hold=True)
    more()
    tap("Move to.*")
    to("move", "Physik")
    result("moved on the drive", until(lambda: "Drittes.txt" in files_in(share / "Physik") and "Drittes.txt" not in files_in(share), 30),
           (files_in(share), files_in(share / "Physik")))
    result("with its contents", until(lambda: content(share / "Physik/Drittes.txt") == "drei\n", 20), content(share / "Physik/Drittes.txt"))


@step("From the drive to the tablet")
def _():
    view()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    more()
    tap("Copy to.*")
    tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    tap("Downloads")
    tap("COPY|Copy|Copy here|SELECT|USE THIS FOLDER|Use this folder")
    result("copied to the tablet", until(lambda: "Aufsatz" in shell("ls /sdcard/Download"), 20), shell("ls /sdcard/Download"))


@step("Several at once, delete")
def _():
    subprocess.run(["sudo", "sh", "-c", f"for i in 1 2 3; do echo $i > {share}/weg$i.txt; done; chown mia {share}/weg*"], check=True)
    view()
    tap(r"weg1(\.txt)?", "text", hold=True)
    tap(r"weg2(\.txt)?", "text")
    tap(r"weg3(\.txt)?", "text")
    say("several: " + shown(40))
    picture("several")
    tap("Delete", "desc,text")
    say("question: " + shown(20))
    tap("OK|Delete|DELETE")
    result("three deleted on the drive", until(lambda: not [it for it in files_in(share) if it.startswith("weg")], 20), files_in(share))


@step("Search")
def _():
    view()
    tap("Search.*", "desc,text")
    shell("input text Versuch; input keyevent ENTER")
    time.sleep(4)
    words = shown()
    result("finds a file in a folder of the drive", "Versuch.txt" in words, words)
    picture("search")
    back(2)


@step("Read-only drive")
def _():
    view("root", 1)
    say("menu there: " + more())
    if find("New folder", seconds=2):
        tap("New folder")
        shell("input text Verboten")
        tap("OK|Create|Save")
        time.sleep(2)
        say("after the try: " + shown(20))
        picture("read-only")
        result("nothing written", "Verboten" not in files_in(school), files_in(school))


@step("Open a file")
def _():
    view()
    tap(r"Aufsatz(\.txt)?", "text")
    time.sleep(3)
    say(f"in front: {front()}; {shown(20)}")
    picture("open-file")
    back(2)


@step("Ways out")
def _():
    # Long press on a place of another app leads to its page in Android's settings.
    view()
    tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    words = nodes()
    names = [n["text"] for n in words if n["id"] in ("title", "android:title") or n["id"].endswith("title")]
    say(f"places: {names}")
    for name in names:
        try:
            tap(re.escape(name), "text", hold=True, seconds=3)
        except LookupError:
            view()
            tap("Show roots|Open navigation drawer|Navigation.*", "desc")
            continue
        time.sleep(5)      # the accessibility service is back and may lead away
        say(f"held {name!r}: in front {front()}")
        if "documentsui" not in front():
            picture("way-out-" + re.sub(r"\W+", "-", name)[:20])
            view()
            tap("Show roots|Open navigation drawer|Navigation.*", "desc")
    view()
    tap(r"Aufsatz(\.txt)?", "text", hold=True)
    tap("Share", "desc,text")
    time.sleep(3)
    say(f"share: {front()}; {shown(50)}")
    picture("share")
    back(2)
    view("local")
    say(f"storage of the tablet: {front()}; {shown(50)}; menu: {more()}")
    picture("local")
    back(2)
    # An app as a file: may a pupil install it?
    adb("push", os.environ["GUPPY_APK"], "/sdcard/Download/fremd.apk")
    shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/fremd.apk")
    view("local")
    tap("Download")
    tap("fremd.apk", "text")
    time.sleep(4)
    say(f"an app file: {front()}; {shown(20)}")
    picture("apk")
    result("nobody installs it", "packageinstaller" not in front().lower() or "allow" in shown(20).lower(), front())
    back(2)


@step("Lock page")
def _():
    view()
    hook("lock")
    time.sleep(3)
    result("the lock page covers it", "documentsui" not in front(), front())
    view()
    result("and it does not come in front of the lock page", "documentsui" not in front(), front())
    picture("locked")
    hook("unlock")
    time.sleep(2)
    say(f"afterwards: {front()}")


@step("Kiosk without the file app")
def _():
    view()
    hook("kiosk", "--es", "package", "com.android.chrome")
    time.sleep(4)
    say(f"in front after the kiosk began: {front()}")
    result("the kiosk closes it", "documentsui" not in front(), front())
    view()
    result("and it does not open again", "documentsui" not in front(), front())
    picture("kiosk")
    hook("kiosk_end")
    time.sleep(3)


@step("Block of the drives")
def _():
    view()
    hook("block_drives")
    time.sleep(3)
    words = shown()
    result("the files are gone from the open window", "Aufsatz" not in words, words)
    picture("blocked")
    tap(r"Physik", "text", seconds=2)
    say("opening a folder: " + shown(20))
    hook("block_drives", "--ez", "on", "false")


@step("Sign-out")
def _():
    say("sign-in " + sign_in())
    view()
    result("there again", "Aufsatz" in shown())
    say("sign-out " + (hook("sign_out") or "ok"))
    time.sleep(4)
    words = shown()
    result("the files are gone from the open window", "Aufsatz" not in words, words)
    picture("signed-out")
    shell("input keyevent HOME; input keyevent APP_SWITCH")
    time.sleep(3)
    say("recent apps: " + shown(20))
    picture("recents")
    shell("input keyevent HOME")


@step("Reset")
def _():
    say("sign-in " + sign_in())
    view()
    hook("reset")
    until(lambda: '"resetting":false' in hook("state"), 90)
    time.sleep(3)
    say(f"in front: {front()}; roots: " + shell(f"content query --uri content://{APP}.files/root")[:200])


@step("Our own page")
def _():
    say("sign-in " + sign_in())
    shell(f"am start -n {APP}/.FilesActivity")
    time.sleep(5)
    say(f"{front()}; {shown(40)}")
    picture("own-page")


the_end()
