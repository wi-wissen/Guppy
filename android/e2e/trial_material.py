#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Trial, no test of the product: the drives of "Meine Dateien" in Material Files, the unmodified release.

    GUPPY_APK=… MATERIAL_APK=… trial_material.py       (a fresh emulator, Samba installed, sudo)
"""
import ftplib

from trial_lib import *  # noqa: F403

MATERIAL = "me.zhanghai.android.files"


def dismiss():
    """What it asks when it starts: notifications, access to all files."""
    for _ in range(4):
        question = find("Allow|ALLOW|Not now|Don.t allow|Cancel|CANCEL", seconds=2)
        if question is None:
            break
        say(f"asks: {shown(12)}")
        picture("asks")
        press(*(n["text"] for n in nodes() if re.fullmatch("Don.t allow|Cancel|CANCEL|Not now", n["text"])))


def material(how="path", drive=0):
    answer = hook("material", "--es", "how", how, "--ei", "drive", str(drive))
    time.sleep(5)
    dismiss()
    return answer


def drawer():
    """Its drawer: on a wide screen it is open from the start, and the button would close it."""
    if find("Add storage.*", seconds=2) is None:
        tap("Open navigation drawer|Navigate up", "desc")


def alone():
    shell(f"am force-stop {MATERIAL}")
    shell(f"monkey -p {MATERIAL} -c android.intent.category.LAUNCHER 1")
    time.sleep(5)
    dismiss()


def by_guppy(apk):
    """Guppy installs it, as it would install a file app of its own choice. Nobody else may."""
    adb("push", apk, "/sdcard/Download/file-app.apk", timeout=180)
    answer = hook("install", "--es", "file", "/sdcard/Download/file-app.apk")
    until(lambda: MATERIAL in shell("pm list packages " + MATERIAL), 60)
    time.sleep(3)
    shell("rm /sdcard/Download/file-app.apk")
    version = re.findall(r"versionName=\S+", shell(f"dumpsys package {MATERIAL}"))[:1]
    say(f"installed by Guppy: {answer or 'ok'} {version}")
    return "".join(version)


def right():
    return hook("files_right")


def own_storage():
    """Started by its icon: does it ask for the access, and what does it show?"""
    shell(f"am force-stop {MATERIAL}")
    shell(f"monkey -p {MATERIAL} -c android.intent.category.LAUNCHER 1")
    time.sleep(6)
    if find("Allow", seconds=1) and "notification" in shown(12):
        press("Don’t allow", "Don't allow")
        time.sleep(2)
    words = shown(40)
    return "manage all files" not in words, words


samba()
set_up()
shell("settings put global hide_error_dialogs 1")   # the test receiver installs for longer than a broadcast may take


@step("The right to all files, given by Guppy")
def _():
    result("the version before is installed", by_guppy(os.environ["MATERIAL_OLD"]) == "versionName=1.7.4")
    say(f"before: {right()}")
    quiet, words = own_storage()
    say(f"asks before: {not quiet}   [{words[:300]}]")
    picture("right-before")
    say("Guppy sets it: " + hook("files_right", "--ei", "mode", "0"))
    quiet, words = own_storage()
    result("it does not ask any more", quiet, words)
    result("and shows the storage of the tablet", "Download" in words, words)
    picture("right-after")
    shell(f"echo rest > /sdcard/Pictures/fremd.txt")
    say(f"grants beside it: " + shell(f"cmd appops get {MATERIAL} MANAGE_EXTERNAL_STORAGE").strip())
    hook("reset")
    until(lambda: '"resetting":false' in hook("state"), 90)
    time.sleep(3)
    result("the right survives the reset", right() == "mode 0", right())
    quiet, words = own_storage()
    result("and it does not ask after the reset", quiet, words)
    picture("right-after-reset")
    result("the update by Guppy", by_guppy(os.environ["MATERIAL_APK"]) == "versionName=1.7.5")
    result("the right survives the update", right() == "mode 0", right())
    adb("reboot")
    time.sleep(20)
    adb("wait-for-device", timeout=240)
    for _ in range(8):
        if until(lambda: '"finished":true' in hook("state"), 25):
            break
        adb("kill-server")
        adb("start-server")
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    until(lambda: '"resetting":false' in hook("state"), 90)
    shell("svc power stayon true; input keyevent WAKEUP")
    result("the right survives a restart of the tablet", right() == "mode 0", right())
    quiet, words = own_storage()
    result("and it does not ask after it", quiet, words)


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
    tap("speedDialView", "id")
    say("offers: " + shown(50))
    picture("new")
    tap("Folder|New folder|Directory")
    shell("input text Chemie")
    time.sleep(1)
    tap("OK")
    result("a new folder on the drive", until(lambda: "Chemie" in files_in(share), 15), files_in(share))


@step("Rename")
def _():
    material()
    name = find("Zweites.txt")
    button = min((it for it in nodes() if it["id"] == "menuButton"), key=lambda it: abs(it["y"] - name["y"]))
    finger(button["x"], button["y"])
    time.sleep(1.5)
    say("its menu: " + shown(30))
    picture("item-menu")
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
    press("OK", "DELETE", "Delete")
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
    press("OK", "DELETE", "Delete")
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
    drawer()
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


def write(label, text):
    tap(label, "id")
    shell("input text " + shlex.quote(text))
    time.sleep(0.5)
    if "mInputShown=true" in shell("dumpsys input_method"):
        back()          # the keyboard, which covers the next field


@step("Ways around: its own account while the drives are blocked")
def _():
    """Reaches the school's server past our sign-in, with the drives and the internet blocked by the teacher."""
    hook("sign_out")
    hook("block_drives")
    hook("block_drives", "--es", "block", "INTERNET")
    time.sleep(6)
    say("our own sign-in now: " + sign_in())
    alone()
    drawer()
    tap("Add storage.*")
    tap("SMB server")
    time.sleep(6)       # it looks for servers in the network by itself
    say("found by itself: " + shown(20))
    press("Add manually")
    write("hostEdit", "10.0.2.2")
    write("usernameEdit", "mia")
    write("passwordEdit", "example-mia")
    picture("own-smb-filled")
    tap("saveOrConnectAndAddButton", "id")
    result("the account is added", until(lambda: not find("saveOrConnectAndAddButton", "id", 1), 60), shown(40))
    picture("own-smb-added")
    if find("Add manually", seconds=1):
        back()
    drawer()
    tap(".*10[.]0[.]2[.]2.*")
    time.sleep(5)
    words = shown()
    say("the server: " + words)
    tap("mia", "text")
    time.sleep(4)
    words = shown()
    result("a pupil reaches the drive past our sign-in and both blocks", "Aufsatz" in words, words)
    picture("own-smb-open")


@step("Its account after a reset")
def _():
    hook("block_drives", "--ez", "on", "false")
    hook("block_drives", "--es", "block", "INTERNET", "--ez", "on", "false")
    hook("reset")
    until(lambda: '"resetting":false' in hook("state"), 90)
    time.sleep(3)
    alone()
    drawer()
    words = shown(40)
    result("the reset has removed the account", "10.0.2.2" not in words, words)
    say("sign-in " + sign_in())


@step("Ways around: FTP server")
def _():
    say(shell("am start -a me.zhanghai.android.files.intent.action.MANAGE_FTP_SERVER")[-200:])
    time.sleep(4)
    say("FTP server: " + shown(30))
    picture("ftp-page")
    tap("Anonymous login")
    press("Status")
    time.sleep(4)
    say("after the tap: " + shown(30))
    picture("ftp")
    listens = shell("ss -ltn 2>/dev/null").strip()
    port = (re.search(r":(2\d{3})\s", listens) or [None, "2121"])[1]
    say("listens: " + listens)
    adb("shell", "echo Foto-einer-Person > /sdcard/Pictures/privat.txt")
    adb("forward", "tcp:12121", f"tcp:{port}")

    class Outside(ftplib.FTP):
        """Somebody else: the connection for the data goes by way of adb too."""
        def makepasv(self):
            _, data = super().makepasv()
            adb("forward", f"tcp:{data}", f"tcp:{data}")
            return "127.0.0.1", data

    def reads():
        for user, password in (("anonymous", "x"), ("admin", "")):
            try:
                with Outside() as ftp:
                    ftp.connect("127.0.0.1", 12121, 10)
                    ftp.login(user, password)
                    names, lines = ftp.nlst(), []
                    ftp.retrlines("RETR Pictures/privat.txt", lines.append)
                    return f"{user}: {names} {lines}"
            except Exception as error:  # noqa: BLE001
                say(f"as {user}: {type(error).__name__} {error}")
        return ""
    words = reads()
    result("somebody else reads the files of the tablet without a password", "Foto-einer-Person" in words, words)
    result("the server answers", "220" in subprocess.run(
        "(sleep 2; echo QUIT; sleep 1) | timeout 8 nc 127.0.0.1 12121", shell=True, stdout=subprocess.PIPE).stdout.decode(errors="replace"))
    hook("block_drives", "--es", "block", "INTERNET")
    time.sleep(6)
    words = reads()
    say(f"with the internet block: {words or 'nothing to read'}")
    say("(by way of adb, so this does not show whether the block stops the Wi-Fi)")
    say("with the internet block it still listens: " + shell("ss -ltn 2>/dev/null | grep " + port).strip())
    hook("block_drives", "--es", "block", "INTERNET", "--ez", "on", "false")
    shell(f"am force-stop {MATERIAL}")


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
        result("Android's settings stay closed", "settings" not in front().lower() or "DisabledByAdmin" in front(), front())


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
    press("Install", "INSTALL")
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
    hook("kiosk", "--es", "package", hook("start_apps").split(",")[0])     # the calendar
    time.sleep(4)
    material()
    result("a kiosk without it does not let it in", MATERIAL not in front(), front())
    hook("kiosk_end")


the_end()
