#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: the drives of "Meine Dateien" in Material Files, the unmodified release.

    GUPPY_APK=… MATERIAL_APK=… trial_material.py       (a fresh emulator, Samba installed, sudo)
"""
from trial_lib import *  # noqa: F403

MATERIAL = "me.zhanghai.android.files"


def material(how="path", drive=0):
    answer = hook("material", "--es", "how", how, "--ei", "drive", str(drive))
    time.sleep(5)
    for _ in range(3):      # what it asks at its first start
        question = find("Allow|ALLOW|Not now|Don.t allow|Cancel|CANCEL", seconds=1)
        if question is None:
            break
        say(f"asks: {shown(12)}")
        picture("asks")
        tap("Don.t allow|Cancel|CANCEL|Not now")
    return answer


def select(name):
    tap(re.escape(name), "text", hold=True)


# Before the setup is finished: afterwards nobody may install anything.
adb("wait-for-device")
say(adb("install", os.environ["MATERIAL_APK"], timeout=180).strip())
samba()
set_up()
say("version " + " ".join(re.findall(r"versionName=\S+", shell(f"dumpsys package {MATERIAL}"))[:1]))
say("sign-in " + sign_in())


@step("Opens the drive without a storage of its own")
def _():
    for how in ("data", "path"):
        say(f"{how}: {material(how)}; in front: {front()}")
        words = shown()
        result(f"{how}: shows the files of the own folder", "Aufsatz" in words, words)
        picture(f"open-{how}")
    material("path", 1)
    words = shown()
    result("the second drive", "Arbeitsblatt" in words, words)


@step("Menus")
def _():
    material()
    say("menu of a folder: " + more())
    picture("menu-folder")
    back()
    select("Aufsatz.txt")
    say("toolbar: " + shown(40))
    say("more: " + more())
    picture("menu-file")
    back(2)


@step("New folder")
def _():
    material()
    tap("Create.*|New.*|Add.*", "desc")
    say("offers: " + shown(30))
    tap("Folder|New folder|Directory")
    shell("input text Chemie")
    time.sleep(1)
    tap("OK")
    result("a new folder on the drive", until(lambda: "Chemie" in files_in(share), 15), files_in(share))


@step("Rename")
def _():
    material()
    select("Zweites.txt")
    more()
    tap("Rename")
    shell("input keyevent KEYCODE_MOVE_HOME; input text Neu")
    time.sleep(1)
    tap("OK")
    result("renamed on the drive", until(lambda: any(it.startswith("Neu") for it in files_in(share)), 15), files_in(share))


@step("Copy")
def _():
    material()
    select("Aufsatz.txt")
    tap("Copy", "desc,text")
    tap("Physik", "text")
    tap("Paste", "desc,text")
    result("copied on the drive", until(lambda: "Aufsatz.txt" in files_in(share / "Physik"), 40), files_in(share / "Physik"))
    result("with its contents", until(lambda: content(share / "Physik/Aufsatz.txt") == "vom Laptop\n", 20), content(share / "Physik/Aufsatz.txt"))
    say("on the screen: " + shown(30))
    picture("copied")


@step("Move")
def _():
    material()
    select("Drittes.txt")
    tap("Cut", "desc,text")
    tap("Physik", "text")
    tap("Paste", "desc,text")
    result("moved on the drive", until(lambda: "Drittes.txt" in files_in(share / "Physik") and "Drittes.txt" not in files_in(share), 40),
           (files_in(share), files_in(share / "Physik")))
    result("with its contents", until(lambda: content(share / "Physik/Drittes.txt") == "drei\n", 20), content(share / "Physik/Drittes.txt"))


@step("Several at once, delete")
def _():
    subprocess.run(["sudo", "sh", "-c", f"for i in 1 2 3; do echo $i > {share}/weg$i.txt; done; chown mia {share}/weg*"], check=True)
    material()
    select("weg1.txt")
    tap("weg2.txt", "text")
    tap("weg3.txt", "text")
    say("several: " + shown(40))
    picture("several")
    tap("Delete", "desc,text")
    say("question: " + shown(20))
    tap("OK|Delete")
    result("three deleted on the drive", until(lambda: not [it for it in files_in(share) if it.startswith("weg")], 30), files_in(share))


@step("Large file")
def _():
    subprocess.run(["sudo", "sh", "-c", f"head -c 200000000 /dev/urandom > {share}/gross.bin; chown mia {share}/gross.bin"], check=True)
    size = "sudo stat -c %s " + shlex.quote(str(share / "Physik/gross.bin"))
    material()
    select("gross.bin")
    tap("Copy", "desc,text")
    tap("Physik", "text")
    begin = time.monotonic()
    tap("Paste", "desc,text")
    done = until(lambda: subprocess.run(size, shell=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL).stdout.strip() == b"200000000", 240)
    result("200 MB copied within the drive", done, f"{time.monotonic() - begin:.0f} s")
    same = subprocess.run(["sudo", "cmp", str(share / "gross.bin"), str(share / "Physik/gross.bin")], check=False).returncode == 0
    result("and it is the same file", same)
    subprocess.run(["sudo", "rm", "-f", str(share / "gross.bin"), str(share / "Physik/gross.bin")], check=False)


@step("Search")
def _():
    material()
    tap("Search.*", "desc,text")
    shell("input text Versuch; input keyevent ENTER")
    time.sleep(6)
    words = shown()
    result("finds a file in a folder of the drive", "Versuch.txt" in words, words)
    picture("search")
    back(2)


@step("Read-only drive")
def _():
    material("path", 1)
    select("Arbeitsblatt.txt")
    tap("Delete", "desc,text")
    tap("OK|Delete")
    time.sleep(3)
    say("after the try: " + shown(20))
    picture("read-only")
    result("nothing deleted", "Arbeitsblatt.txt" in files_in(school), files_in(school))


@step("Open a file")
def _():
    material()
    tap("Aufsatz.txt", "text")
    time.sleep(3)
    say(f"in front: {front()}; {shown(30)}")
    picture("open-file")
    back(2)


@step("Ways around: its drawer")
def _():
    material()
    tap("Open navigation drawer|Navigate up|Open.*", "desc")
    say("drawer: " + shown(40))
    picture("drawer")
    tap("Add storage.*")
    say("add storage: " + shown(30))
    picture("add-storage")
    tap("SMB server|SMB.*", "text")
    time.sleep(3)
    say("a network drive of its own: " + shown(30))
    picture("own-smb")
    result("its own network accounts can be added", "SMB" in shown(40) or "Hostname" in shown(40), front())


@step("Ways around: FTP server")
def _():
    say(shell(f"am start -a me.zhanghai.android.files.intent.action.MANAGE_FTP_SERVER {MATERIAL}")[-200:])
    time.sleep(3)
    say("FTP server: " + shown(30))
    tap("Status|FTP server|OFF|Off|Start.*")
    time.sleep(3)
    say("after the tap: " + shown(30))
    say("listens: " + shell("ss -ltn 2>/dev/null | grep -E '2121|21 '"))
    picture("ftp")


@step("Ways around: storage of the tablet and settings")
def _():
    shell(f"am force-stop {MATERIAL}")
    shell(f"monkey -p {MATERIAL} -c android.intent.category.LAUNCHER 1")
    time.sleep(5)
    say(f"started by itself: {front()}; {shown(40)}")
    picture("alone")
    button = find("Allow|ALLOW|Grant.*|OK", seconds=3)
    if button:
        tap("Allow|ALLOW|Grant.*|OK")
        time.sleep(6)
        say(f"after allowing: {front()}")
        picture("alone-allowed")
        result("Android's settings stay closed", "settings" not in front().lower(), front())


@step("Ways around: an app file")
def _():
    shell(f"am force-stop {MATERIAL}")
    subprocess.run(["sudo", "cp", os.environ["GUPPY_APK"], str(share / "fremd.apk")], check=True)
    subprocess.run(["sudo", "chown", "mia", str(share / "fremd.apk")], check=True)
    material()
    tap("fremd.apk", "text")
    time.sleep(2)
    say("asks: " + shown(20))
    picture("apk")
    tap("Install.*")
    time.sleep(8)
    say(f"then: {front()}; {shown(20)}")
    picture("apk-install")
    subprocess.run(["sudo", "rm", str(share / "fremd.apk")], check=False)
    back(3)


@step("Sign-out while it is open")
def _():
    material()
    result("there", "Aufsatz" in shown())
    say("sign-out " + (hook("sign_out") or "ok"))
    time.sleep(5)
    words = shown()
    result("the files are gone from the open window", "Aufsatz" not in words, words)
    picture("signed-out")
    try:
        tap("Physik", "text", seconds=2)
        words = shown()
        result("a folder does not open any more", "Versuch" not in words, words)
        picture("signed-out-folder")
    except LookupError as error:
        say(str(error)[:200])


@step("After a reset")
def _():
    hook("reset")
    until(lambda: '"resetting":false' in hook("state"), 90)
    time.sleep(3)
    say("sign-in " + sign_in())
    material()
    words = shown()
    result("opens the drive again without anything by hand", "Aufsatz" in words, words)
    picture("after-reset")


@step("Lock page and kiosk")
def _():
    hook("lock")
    time.sleep(3)
    result("the lock page covers it", MATERIAL not in front(), front())
    hook("unlock")
    time.sleep(2)
    hook("kiosk", "--es", "package", "com.android.chrome")
    time.sleep(4)
    material()
    result("a kiosk without it does not let it in", MATERIAL not in front(), front())
    hook("kiosk_end")


the_end()
