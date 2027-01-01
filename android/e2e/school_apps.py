#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Apps by way of the school: the original school server and cache of Goldfish OS on this computer, and the app on an
emulator.

    GUPPY_APK=… GUPPY_APK_NEXT=… GOLDFISH_OS=../goldfish-os school_apps.py

Prints "ok" and "FAIL" lines as run.sh does. The sites and the proxy of apps.py are the internet, for the tablet and for
the cache. Needs what apps.py needs, and nginx. With --rehearsal the part without a tablet runs alone.
"""
import base64
import concurrent.futures
import hashlib
import http.client
import io
import json
import os
import pathlib
import re
import shutil
import signal
import ssl
import subprocess
import sys
import time
import zipfile

import apps as web
from apps import APP, HOST, NEXT, asked, check, free, good, hook, installed, maker, maker_signer, other, other_signer, until

HERE = pathlib.Path(__file__).resolve().parent
GOLDFISH = pathlib.Path(os.environ["GOLDFISH_OS"]).resolve()
HERE_IS = "10.0.2.2"                    # this computer, as the emulator sees it
own = "org.example.e2e.own"
large = "org.example.e2e.large"          # comes in several parts
folder = web.work / "school"
folder.mkdir()
GOOD, BUILD = f"{HOST}/{good}.apk", f"https://f-droid.org/repo/{free}_2.apk"
INDEX = f"https://f-droid.org/api/v1/packages/{free}"
# An app of the standard list that comes from the newest release at GitHub (StandardApps.kt), with a file of our own.
STUDIO = "io.github.artcraftandroid.tooncraft"
RELEASES = "https://github.com/bearcraft-studios/tooncraft/releases"
FROM_RELEASE = f"{RELEASES}/download/v9.1-beta/tooncraft-9.1-beta-android-arm64.apk"
school = ready = None


def start_school():
    global school, ready
    environment = {**os.environ, "GUPPY_CACHE": "internet", "https_proxy": f"http://127.0.0.1:{web.PORT}", "SSL_CERT_FILE": str(web.work / "trusted.crt")}
    (folder / "state").mkdir()
    (folder / "state/settings.json").write_text('{"distribute": true}')
    school = subprocess.Popen(
        [os.environ.get("GUPPY_PYTHON", sys.executable), str(HERE.parent / "server/src/test/python/school_server.py"), str(GOLDFISH), str(folder),
         "127.0.0.1", "", "", "r12-01"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=open(web.work / "school.log", "wb"), env=environment)
    line = school.stdout.readline()
    if not line:
        print("the school server has ended:\n" + (web.work / "school.log").read_text(errors="replace")[-3000:], flush=True)
    ready = json.loads(line)


def page(command, **more):
    """What the page "Tablets" of the app "Schulserver" does."""
    school.stdin.write(json.dumps({"command": "tablets_" + command, **more}).encode() + b"\n")
    school.stdin.flush()
    return json.loads(school.stdout.readline())


def hand_out(*names, **more):
    entries = {good: {"package": good, "source": GOOD, "signer": maker_signer}, free: {"package": free, "source": "fdroid"},
               own: {"package": own, "source": "server", "signer": maker_signer},
               large: {"package": large, "source": "server", "signer": maker_signer}}
    answer = page("put", text=json.dumps({"version": 1, "apps": [entries[it] for it in names], **more}))
    check(f"the school server takes the list of {len(names)} apps", answer == {"ok": True}, answer)


def take(contents):
    return page("upload", data=base64.b64encode(contents).decode(), first=True, last=True)


def upload(version, store=maker):
    return take(web.app(own, version, store))


def xapk(version, foreign=None, more=()):
    """As a publisher gives it to the school: the app and its parts for processors and languages. [foreign]: this part is
    signed by somebody else."""
    inside = io.BytesIO()
    with zipfile.ZipFile(inside, "w") as file:
        file.writestr("manifest.json", json.dumps({"xapk_version": 2, "package_name": large}))
        file.writestr(f"{large}.apk", web.app(large, version, maker))
        for part, abi in (("config.x86_64", "x86_64"), ("config.arm64_v8a", "arm64-v8a"), ("config.de", None), ("config.fr", None)):
            file.writestr(f"{part}.apk", web.app(large, version, other if part == foreign else maker, abi, split=part))
        for name in more:
            file.writestr(name, bytes(1000))
    return inside.getvalue()


def refuses():
    """What the school server does not even keep, with a reason in German."""
    for contents, reason, name in (
            (xapk(3, foreign="config.de"), "gehören nicht zusammen", "parts by different makers"),
            (xapk(3, more=[f"Android/obb/{large}/main.3.{large}.obb"]), "Zusatzdateien (OBB)", "an app with extra files"),
            (b"\x01" + os.urandom(5000), "verschlüsselt", "an encrypted APKM")):
        answer = take(contents)
        check(f"the school server refuses {name}", reason in answer.get("error", ""), answer)


# --- The other tablets of the room

def classmate(address):
    """Loads as a tablet does. The contents, or None."""
    context = ssl.create_default_context(cafile=str(folder / "state/tls/cache.crt"))
    context.check_hostname = False
    end = time.monotonic() + 90
    while time.monotonic() < end:
        connection = http.client.HTTPSConnection("127.0.0.1", 47111, timeout=60, context=context)
        connection.request("GET", "/android/" + hashlib.sha256(address.encode()).hexdigest())
        answer = connection.getresponse()
        data = answer.read()
        connection.close()
        if answer.status != 503:
            return data if answer.status == 200 else None
        time.sleep(0.5)
    return None


def room_of_nine():
    """Nine tablets that load the list like the emulator, at the same time."""
    pool = concurrent.futures.ThreadPoolExecutor(9)
    return [pool.submit(lambda: (classmate(GOOD), classmate(INDEX) and classmate(BUILD))) for _ in range(9)]


REST = 61     # seconds after a failure in which the cache does not ask the publisher again: PAUSE in goldfish_android_cache.py, and one


def later():
    """Ten minutes later: the cache asks again whether something has changed."""
    for kept in (folder / "cache/android").glob("*.json"):
        data = json.loads(kept.read_text())
        kept.write_text(json.dumps({**data, "checked": data["checked"] - 700}))


def loads(program, address, code=200):
    return sum(1 for it in web.agents if it == (program, address, code))


def nginx(sign):
    master = (folder / "nginx.pid").read_text().strip()
    workers = subprocess.run(["pgrep", "-P", master], stdout=subprocess.PIPE, check=True).stdout.split()
    for process in [master, *workers]:
        os.kill(int(process), sign)


# --- The checks

def one_download(others):
    for number, (first, second) in enumerate(it.result(120) for it in others):
        if (first, second) != (web.files[GOOD], web.files[BUILD]):
            check(f"tablet {number + 2} got the right files", False, (first and len(first), second and len(second)))
    check("one request to the internet for the app from a fixed address", loads("goldfish-os", GOOD) == 1, web.agents)
    check("and for the app from F-Droid", loads("goldfish-os", BUILD) == 1, web.agents)


def tests():
    if not web.set_up([], room="tab", home={"dock": ["org.example.e2e.setup"]}):
        return
    web.results({APP: ("CURRENT", 1, "a tablet without any app")}, first=True)
    answer = hook("E2eServerReceiver", "code", address=HERE_IS)
    check("shows the code of the school server", answer == ready["code"], answer)
    hook("E2eServerReceiver", "pair", address=HERE_IS, password=ready["main_password"])
    if not web.reconnected():
        return

    print("\n== The start screen of the school", flush=True)

    def start_screen(name, wanted):
        """The school server is asked again, and what then stands at the bottom and in the sets."""
        hook("E2eServerReceiver", "run")
        if not web.reconnected():
            return False
        found = asked("E2eServerReceiver", "status").get("start_screen")
        return check(name, found == wanted, found)
    everything = (good, free, own)
    if not start_screen("without a word of the server it stays as at the setup", "[org.example.e2e.setup] []"):
        return
    hand_out(*everything, home={"dock": ["org.example.e2e.one"]}, app_sets=[{"name": "Test", "items": [good]}])
    start_screen("taken over from the server, with the sets of apps", "[org.example.e2e.one] [Test]")
    hand_out(*everything, home={"dock": ["org.example.e2e.two"]}, app_sets=[{"name": "Reading", "items": [good]}])
    start_screen("changed there, changed here", "[org.example.e2e.two] [Reading]")
    hand_out(*everything)
    start_screen("removed there: again as at the setup", "[org.example.e2e.setup] []")

    print("\n== Ten tablets at the same time", flush=True)
    web.pause[0] = 3
    others = room_of_nine()
    web.search()
    web.results({
        good: ("UPDATED", 1, "the list came from the school server, the app from the cache"),
        free: ("UPDATED", 2, "F-Droid: the newest version for this processor"),
        own: ("UPDATED", 1, "the app the school has uploaded"),
    }, 240)
    one_download(others)
    web.pause[0] = 0
    whole = [it for it in web.agents if it[0] == "Guppy" and it[1].endswith(".apk") and it[2] == 200]
    check("the tablet itself loaded none of them from the internet", not whole, whole)
    check("but compared the signature of the app without a signer in the list", loads("Guppy", BUILD, 206) == 1, web.agents)

    print("\n== An app in several parts", flush=True)

    def search():
        """With the list as it is on the server now."""
        hook("E2eServerReceiver", "run")
        web.reconnected()
        web.search()
    hand_out(*everything, large)
    answer = take(xapk(1))
    check("the school server takes an XAPK", answer.get("app", {}).get("version_code") == 1, answer)
    search()
    web.results({large: ("UPDATED", 1, "the tablet installs it")}, 240)

    def parts():
        found = re.search(r"splits=\[(.*?)\]", web.shell(f"dumpsys package {large}"))
        return found and {it.strip().split(":")[0] for it in found[1].split(",")}
    check("with the parts for its processor and languages only", parts() == {"base", "config.x86_64", "config.de"}, parts())
    refuses()
    answer = take(xapk(2))
    check("and takes the next version", answer.get("app", {}).get("version_code") == 2, answer)
    signed = page("get")["text"]
    list_ = json.loads(signed)
    next(it for it in list_["apps"] if it["package"] == large)["signer"] = other_signer
    page("put", text=json.dumps(list_))
    search()
    web.results({large: ("WRONG_SIGNER", 1, "signed by somebody else than the list says: the tablet refuses it")}, 240)
    page("put", text=signed)
    search()
    web.results({large: ("UPDATED", 2, "with the right signer it is updated")}, 240)
    check("again only with its own parts", parts() == {"base", "config.x86_64", "config.de"}, parts())
    hand_out(*everything)

    print("\n== A cache with wrong files", flush=True)
    web.files[GOOD] = web.app(good, 2, maker)
    later()
    check("the cache has version 2", classmate(GOOD) == web.files[GOOD])
    kept = json.loads((folder / "cache/android" / (hashlib.sha256(GOOD.encode()).hexdigest() + ".json")).read_text())
    (folder / "cache/android" / kept["file"]).write_bytes(web.app(good, 9, other))
    web.agents.clear()
    web.search()
    web.results({good: ("UPDATED", 2, "the forged file is refused, the right one comes from the internet")})
    check("loaded by the tablet itself", loads("Guppy", GOOD) == 1, web.agents)

    print("\n== The internet is off, the cache is on", flush=True)
    web.files[GOOD] = web.app(good, 3, maker)
    later()
    check("the cache has version 3", classmate(GOOD) == web.files[GOOD])
    answer = upload(2, other)
    check("the school server refuses an app by somebody else", "signiert" in answer.get("error", ""), answer)
    answer = upload(2)
    check("and takes the next version", answer.get("app", {}).get("version_code") == 2, answer)
    web.offline.set()
    later()             # even if the cache wants to ask again
    web.search()
    web.results({
        good: ("UPDATED", 3, "the app from a fixed address is updated"),
        free: ("CURRENT", 2, "F-Droid: nothing new, and no error"),
        own: ("UPDATED", 2, "the app of the school is updated"),
    }, 240)
    web.offline.clear()
    internet_back = time.monotonic()

    print("\n== The cache hangs", flush=True)
    web.files[GOOD] = web.app(good, 4, maker)
    nginx(signal.SIGSTOP)
    web.search()
    web.results({good: ("UPDATED", 4, "the app comes from the internet"), free: ("CURRENT", 2, "F-Droid too")}, 240)
    nginx(signal.SIGCONT)

    print("\n== The list changes", flush=True)
    hand_out(free, own)
    hook("E2eServerReceiver", "run")
    if not web.reconnected():
        return
    web.search()
    web.results({free: ("CURRENT", 2, "an app that is still listed stays"), own: ("CURRENT", 2, "the other one too")})
    check("an app that is not listed any more stays during the lesson", installed(good) == 4, installed(good))
    hook("E2eReceiver", "reset")
    check("and goes with the next reset", until(lambda: installed(good) is None, 90), installed(good))
    check("the others stay", (installed(free), installed(own)) == (2, 2), (installed(free), installed(own)))
    until(lambda: asked("E2eReceiver", "state").get("resetting") is False, 60)

    def missing():
        """USB debugging stays open here, otherwise the test could not go on."""
        return [it for it in asked("E2eReceiver", "state").get("missing_rules", ["no answer"]) if it != "no_debugging_features"]
    check("and nobody else can install or remove anything", until(lambda: not missing(), 30), missing())

    print("\n== Guppy itself through the cache", flush=True)
    following = pathlib.Path(NEXT).read_bytes()
    web.offer(following)
    # What the cache could not load while the internet was off it does not ask for again so soon.
    time.sleep(max(0, internet_back + REST - time.monotonic()))
    later()
    web.agents.clear()
    web.search()
    check("the new version runs", until(lambda: asked("E2eReceiver", "state").get("version") == 2, 180), asked("E2eReceiver", "state"))
    if not web.reconnected():
        return
    address = f"{web.BASE}/guppy.apk"
    check("loaded by the cache alone", (loads("goldfish-os", address), loads("Guppy", address)) == (1, 0), web.agents)

    print("\n== The newest release at GitHub", flush=True)
    names = [it for it in json.loads((HERE.parents[1] / "shared/config-fixtures/valid/android-remove.json").read_text())["remove"] if it != "animation"]
    web.agents.clear()      # from here on: the tablet may look by itself as soon as it has the new list
    page("put", text=json.dumps({"version": 1, "remove": names}))
    hook("E2eServerReceiver", "run")
    if not web.reconnected():
        return
    time.sleep(REST)        # the cache looks at its lists once a minute
    web.search()
    # The real signer is on the list, and this file is not by them. So the tablet asks the publisher once more, past the cache.
    web.results({STUDIO: ("WRONG_SIGNER", None, "a file by somebody else is not installed")}, 240)
    check("the cache found the same file as the tablet, and loaded it once", loads("goldfish-os", FROM_RELEASE) == 1, web.agents)
    hand_out(free, own)
    hook("E2eServerReceiver", "run")
    if not web.reconnected():
        return

    print("\n== Server and cache are off", flush=True)
    stop_school()
    check("the tablet has an older version so far", (web.installed(free) or 0) < 4, web.installed(free))
    web.publish("4.0", free, 4, {4: web.app(free, 4, maker)})
    web.search()
    web.results({
        # Within ten minutes after its start the tablet looks by itself. If that was just now, this search finds it done.
        free: (("UPDATED", "CURRENT"), 4, "F-Droid: as without a school server"),
        own: ("NO_SERVER", 2, "the app of the school stays as it is"),
    }, 240)
    crash = web.shell("logcat -d -b crash -v brief")
    check("the app has not crashed", "wi_wissen" not in crash, crash[-600:])


def rehearsal():
    """Everything that needs no tablet."""
    check("Guppy's list", classmate(f"{web.BASE}/stable.json") == web.files[f"{web.BASE}/stable.json"])
    web.offer(web.app(good, 7, maker))
    later()
    for name in ("stable.json", "guppy.apk"):
        check(f"Guppy's next version, {name}", classmate(f"{web.BASE}/{name}") == web.files[f"{web.BASE}/{name}"])
    web.pause[0] = 1
    one_download(room_of_nine())
    web.files[GOOD] = web.app(good, 2, maker)
    later()
    check("a new version", classmate(GOOD) == web.files[GOOD])
    check("nothing else", classmate(f"{HOST}/other.apk") is None)
    web.offline.set()
    later()
    check("without internet", classmate(GOOD) == web.files[GOOD])
    nginx(signal.SIGSTOP)
    nginx(signal.SIGCONT)
    web.offline.clear()
    page("put", text='{"version": 1}')
    time.sleep(REST)        # the cache looks at its lists once a minute
    check("the newest release at GitHub", classmate(FROM_RELEASE) == web.files[FROM_RELEASE])
    check("loaded once", loads("goldfish-os", FROM_RELEASE) == 1, web.agents)
    hand_out(own, large)
    check("an app in several parts", take(xapk(1)).get("app", {}).get("package") == large)
    refuses()
    check("the app of the school", upload(2).get("app", {}).get("version_code") == 2)
    stop_school()


def stop_school():
    if school and school.poll() is None:
        school.stdin.close()
        school.wait(20)


def main():
    print("\n== Apps by way of the school", flush=True)
    complete, status = False, 1
    try:
        web.internet()
        web.files[GOOD] = web.app(good, 1, maker)
        web.publish("2.0", free, 3, {3: web.app(free, 3, maker, "mips64"), 2: web.app(free, 2, maker, "x86_64")})
        # The version of Guppy that is installed is the newest. Without any release the cache would remember for ten
        # minutes that there is none, and the tablet would look for the next one itself.
        released = b"PK\x03\x04 version 1"
        web.files[f"{web.BASE}/guppy.apk"] = released
        web.files[f"{web.BASE}/stable.json"] = json.dumps({
            "version_code": 1, "url": f"{web.BASE}/guppy.apk", "sha256": hashlib.sha256(released).hexdigest()}).encode()
        web.files[f"{RELEASES}/latest"] = f"{RELEASES}/tag/v9.1-beta"
        web.files[FROM_RELEASE] = web.app(STUDIO, 9, maker)
        start_school()
        hand_out(good, free, own)
        answer = upload(1)
        check("the school server takes an app", answer.get("app", {}).get("package") == own, answer)
        if "--rehearsal" in sys.argv:
            rehearsal()
        else:
            tests()
        complete = True
    finally:
        stop_school()
        out = web.out if web.out != web.work else pathlib.Path()
        for source, name in ((web.work / "school.log", "school-apps.log"), (folder / "access.log", "school-apps-access.log")):
            if source.exists():
                shutil.copy(source, out / name)
        if "--rehearsal" in sys.argv:
            status = 0 if complete and not web.failed else 1
        else:
            status = web.end("Apps by way of the school", "logcat-school-apps.txt", complete)
            web.adb("uninstall", own)
            web.adb("uninstall", large)
        shutil.rmtree(web.work, ignore_errors=True)
    return status


if __name__ == "__main__":
    sys.exit(main())
