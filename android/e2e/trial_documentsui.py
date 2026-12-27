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


@step("Opens at the right drive")
def _():
    for how in ("root",):
        shell("input keyevent HOME")
        time.sleep(1)
        say(f"{how}: {view(how)}; in front: {front()}")
        words = shown()
        result(f"{how}: shows the files of the own folder", "Aufsatz" in words, words)
        picture(f"open-{how}")
    view("root", 1)
    words = shown()
    result("root: the second drive", "Arbeitsblatt" in words, words)


def places():
    """The list of places: always there on a wide screen, behind a button on a narrow one."""
    if find("Show roots|Open navigation drawer|Navigation.*", "desc", seconds=1):
        tap("Show roots|Open navigation drawer|Navigation.*", "desc")


def place(name):
    places()
    tap(re.escape(name), "text")


@step("The drawer: drives beside the tablet's storage")
def _():
    view()
    places()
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
    select(r"Aufsatz(\.txt)?")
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
    press("OK")
    result("a new folder on the drive", until(lambda: "Chemie" in files_in(share), 15), files_in(share))


@step("Rename")
def _():
    view()
    select(r"Zweites(\.txt)?")
    more()
    tap("Rename")
    shell("input keyevent KEYCODE_MOVE_HOME; input text Neu")
    time.sleep(1)
    picture("rename")
    press("OK")
    result("renamed on the drive", until(lambda: any(it.startswith("Neu") for it in files_in(share)), 15), files_in(share))


def to(entry, folder):
    """In the picker for the destination."""
    say("destination: " + shown(40))
    place("Eigener Ordner")
    time.sleep(2)
    tap(folder, "text")
    time.sleep(1)
    picture("destination-" + entry)
    press("COPY", "Copy", "MOVE", "Move", "SELECT", "Select")


@step("Copy")
def _():
    view()
    select(r"Aufsatz(\.txt)?")
    more()
    tap("Copy to.*")
    to("copy", "Physik")
    result("copied on the drive", until(lambda: "Aufsatz.txt" in files_in(share / "Physik"), 30), files_in(share / "Physik"))
    result("with its contents", until(lambda: content(share / "Physik/Aufsatz.txt") == "vom Laptop\n", 20), content(share / "Physik/Aufsatz.txt"))


def inode(path):
    return subprocess.run(["sudo", "stat", "-c", "%i", str(path)], stdout=subprocess.PIPE).stdout.decode().strip()


@step("Move")
def _():
    before = inode(share / "Drittes.txt")
    view()
    select(r"Drittes(\.txt)?")
    more()
    tap("Move to.*")
    to("move", "Physik")
    result("moved on the drive", until(lambda: "Drittes.txt" in files_in(share / "Physik") and "Drittes.txt" not in files_in(share), 30),
           (files_in(share), files_in(share / "Physik")))
    result("by the server itself: the same file, not a copy", before and before == inode(share / "Physik/Drittes.txt"), (before, inode(share / "Physik/Drittes.txt")))
    result("with its contents", until(lambda: content(share / "Physik/Drittes.txt") == "drei\n", 20), content(share / "Physik/Drittes.txt"))


@step("From the drive to the tablet")
def _():
    view()
    select(r"Aufsatz(\.txt)?")
    more()
    tap("Copy to.*")
    say("destination: " + shown(30))        # it begins in the downloads of the tablet
    picture("destination-tablet")
    press("COPY", "Copy")
    result("copied to the tablet", until(lambda: "Aufsatz" in shell("ls /sdcard/Download"), 20), shell("ls /sdcard/Download"))


@step("Several at once, delete")
def _():
    subprocess.run(["sudo", "sh", "-c", f"for i in 1 2 3; do echo $i > {share}/weg$i.txt; done; chown mia {share}/weg*"], check=True)
    view()
    select(r"weg1(\.txt)?")
    tap(r"weg2(\.txt)?", "text")
    tap(r"weg3(\.txt)?", "text")
    say("several: " + shown(40))
    picture("several")
    tap("Delete", "desc,text")
    say("question: " + shown(20))
    press("OK", "DELETE")
    result("three deleted on the drive", until(lambda: not [it for it in files_in(share) if it.startswith("weg")], 20), files_in(share))


@step("Large file")
def _():
    large, copy = share / "gross.bin", share / "Physik/gross.bin"
    subprocess.run(["sudo", "sh", "-c", f"head -c 200000000 /dev/urandom > {large}; chown mia {large}"], check=True)
    view()
    select("gross.bin")
    more()
    tap("Copy to.*")
    begin = time.monotonic()
    to("large", "Physik")
    size = "sudo stat -c %s " + shlex.quote(str(copy))
    done = until(lambda: subprocess.run(size, shell=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL).stdout.strip() == b"200000000", 240)
    result("200 MB copied within the drive", done, f"{time.monotonic() - begin:.0f} s")
    result("and it is the same file", until(lambda: subprocess.run(["sudo", "cmp", str(large), str(copy)], check=False).returncode == 0, 20))
    subprocess.run(["sudo", "rm", "-f", str(large), str(copy)], check=False)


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
        press("OK")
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
    places()
    words = nodes()
    names = [n["text"] for n in words if n["id"] == "title" and n["x"] < 500]
    say(f"places: {names}")
    for name in names:
        try:
            tap(re.escape(name), "text", hold=True, seconds=3)
        except LookupError:
            view()
            places()
            continue
        time.sleep(5)      # the accessibility service is back and may lead away
        say(f"held {name!r}: in front {front()}")
        if "documentsui" not in front():
            picture("way-out-" + re.sub(r"\W+", "-", name)[:20])
            view()
            places()
    view()
    select(r"Aufsatz(\.txt)?")
    tap("Share", "desc,text")
    time.sleep(3)
    say(f"share: {front()}; {shown(50)}")
    picture("share")
    back(2)
    view("local")
    say(f"storage of the tablet: {front()}; {shown(50)}; menu: {more()}")
    picture("local")
    back(2)
    back()


@step("An app as a file")
def _():
    # An app as a file: may a pupil install it?
    adb("push", os.environ["GUPPY_APK"], "/sdcard/Download/fremd.apk")
    shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/fremd.apk")
    view("local")
    tap("Download", "text")
    tap("fremd.apk", "text")
    time.sleep(4)
    say(f"an app file: {front()}; {shown(20)}")
    picture("apk")
    result("nobody installs it", "packageinstaller" not in front().lower() or "allow" in shown(20).lower(), front())
    back(2)


@step("Kiosk with another app: how far does the file app lead")
def _():
    allowed = hook("start_apps").split(",")[0]
    hook("kiosk", "--es", "package", f"{allowed},{APP}")
    time.sleep(4)
    say("lock task " + "".join(re.findall(r"\"lock_task\":\d", hook("state"))))
    say(f"kiosk with {allowed}; Android allows: " + shell("dumpsys activity activities | grep -A3 -i 'mLockTaskPackages'")[:400])
    try:
        view()
        result("the drive opens in the kiosk", "documentsui" in front(), front())
        select(r"Aufsatz(\.txt)?")
        tap("Share", "desc,text")
        time.sleep(3)
        words = shown(50)
        result("the share menu names the file only", "0:Aufsatz" not in words and "Aufsatz.txt" in words, words)
        picture("kiosk-share")
        for target in ("Quick Share", "Gmail", "Drive", "Messages", "Chrome", "Bluetooth", "Messaging"):
            view()
            select(r"Aufsatz(\.txt)?")
            tap("Share", "desc,text")
            time.sleep(3)
            if not find(target, seconds=1):
                continue
            tap(target, "text")
            time.sleep(5)
            result(f"share to {target} stays closed", any(it in front() for it in ("documentsui", APP, "hooser", "android/")), f"{front()}; {shown(20)}")
            picture("kiosk-to-" + target.replace(" ", ""))
        for viewer in ("Chrome", "HTML Viewer"):
            view()
            tap(r"Aufsatz(\.txt)?", "text")
            time.sleep(4)
            if not find(viewer, seconds=2):
                say(f"no choice of {viewer}: {front()}; {shown(20)}")
                continue
            tap(viewer, "text")
            if find("Just once|JUST ONCE", seconds=2):
                press("Just once", "JUST ONCE")
            time.sleep(6)
            say(f"opened with {viewer}: {front()}; {shown(30)}")
            picture("kiosk-viewer-" + viewer.replace(" ", ""))
        view("local")
        say(f"the tablet's storage: {front()}; {shown(30)}")
    finally:
        hook("kiosk_end")
        time.sleep(3)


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
    hook("kiosk", "--es", "package", hook("start_apps").split(",")[0])     # the calendar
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
    result("there before", "Aufsatz" in shown(), front())
    hook("block_drives")
    try:
        time.sleep(4)
        words = shown()
        result("the files are gone from the open window", "Aufsatz" not in words, f"{front()}; {words}")
        picture("blocked")
        shell("monkey -p " + ("com.google.android.documentsui" if "google" in shell("pm list packages documentsui") else "com.android.documentsui")
              + " -c android.intent.category.LAUNCHER 1")
        time.sleep(4)
        words = shown()
        result("no drive in the list of places", "Eigener Ordner" not in words, f"{front()}; {words}")
        picture("blocked-places")
    finally:
        hook("block_drives", "--ez", "on", "false")
        time.sleep(3)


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
