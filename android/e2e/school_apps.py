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
import json
import os
import pathlib
import shutil
import signal
import ssl
import subprocess
import sys
import time

import apps as web
from apps import APP, HOST, NEXT, asked, check, free, good, hook, installed, maker, maker_signer, other, until

HERE = pathlib.Path(__file__).resolve().parent
GOLDFISH = pathlib.Path(os.environ["GOLDFISH_OS"]).resolve()
HERE_IS = "10.0.2.2"                    # this computer, as the emulator sees it
own = "org.example.e2e.own"
folder = web.work / "school"
folder.mkdir()
GOOD, BUILD = f"{HOST}/{good}.apk", f"https://f-droid.org/repo/{free}_2.apk"
INDEX = f"https://f-droid.org/api/v1/packages/{free}"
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
    return tell("tablets_" + command, **more)


def tell(command, **more):
    school.stdin.write(json.dumps({"command": command, **more}).encode() + b"\n")
    school.stdin.flush()
    return json.loads(school.stdout.readline())


def hand_out(*names, **more):
    entries = {good: {"package": good, "source": GOOD, "signer": maker_signer}, free: {"package": free, "source": "fdroid"},
               own: {"package": own, "source": "server", "signer": maker_signer}}
    answer = page("put", text=json.dumps({"version": 1, "apps": [entries[it] for it in names], **more}))
    check(f"the school server takes the list of {len(names)} apps", answer == {"ok": True}, answer)


def upload(version, store=maker):
    return page("upload", data=base64.b64encode(web.app(own, version, store)).decode(), first=True, last=True)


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
    hook("E2eServerReceiver", "pair", address=HERE_IS, password=ready["admin_password"])
    time.sleep(13)      # new rules: USB debugging is locked again
    if not web.reconnected():
        return

    print("\n== The start screen of the school", flush=True)

    def start_screen(name, wanted):
        """The school server is asked again, and what then stands at the bottom and in the sets."""
        hook("E2eServerReceiver", "run")
        time.sleep(13)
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

    print("\n== The cache hangs", flush=True)
    web.files[GOOD] = web.app(good, 4, maker)
    nginx(signal.SIGSTOP)
    web.search()
    web.results({good: ("UPDATED", 4, "the app comes from the internet"), free: ("CURRENT", 2, "F-Droid too")}, 240)
    nginx(signal.SIGCONT)

    print("\n== The list changes", flush=True)
    hand_out(free, own)
    hook("E2eServerReceiver", "run")
    time.sleep(13)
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

    print("\n== The school server has a file for a newer Guppy", flush=True)
    ours = [{"package": free, "source": "fdroid"}, {"package": own, "source": "server", "signer": maker_signer}]
    tell("newer", text=json.dumps({"version": 1, "apps": ours, "home": {"dock": ["org.example.e2e.new"], "pages": [["org.example.e2e.new"]]}}))

    def keeps(when):
        now = asked("E2eServerReceiver", "status")
        check(f"{when}: the tablet has the settings it had", now.get("start_screen") == "[org.example.e2e.setup] []", now)
        check("and says that the others are for a newer version", now.get("problem") == "NEWER_SETTINGS", now)
    hook("E2eServerReceiver", "run")
    keeps("asked")
    hook("E2eReceiver", "reset")
    time.sleep(5)
    until(lambda: asked("E2eReceiver", "state").get("resetting") is False, 90)
    hook("E2eServerReceiver", "run")
    keeps("after a reset")
    # What the newer version will know. This one could read it too, but it does not ask again before it is replaced.
    hand_out(free, own, home={"dock": ["org.example.e2e.two"]})

    print("\n== Guppy itself through the cache", flush=True)
    following = pathlib.Path(NEXT).read_bytes()
    web.offer(following)
    later()
    web.agents.clear()
    web.search()
    check("the new version runs", until(lambda: asked("E2eReceiver", "state").get("version") == 2, 180), asked("E2eReceiver", "state"))
    time.sleep(13)
    if not web.reconnected():
        return
    address = f"{web.BASE}/guppy.apk"
    check("loaded by the cache alone", (loads("goldfish-os", address), loads("Guppy", address)) == (1, 0), web.agents)

    def start_screen_now():
        return asked("E2eServerReceiver", "status").get("start_screen")
    # Nobody tells it to: the new version asks the server when it starts, after up to a minute.
    check("and it takes the settings from the server by itself", until(lambda: start_screen_now() == "[org.example.e2e.two] []", 120), start_screen_now())
    time.sleep(13)
    if not web.reconnected():
        return

    print("\n== Server and cache are off", flush=True)
    stop_school()
    web.publish("4.0", free, 4, {4: web.app(free, 4, maker)})
    web.search()
    web.results({
        free: ("UPDATED", 4, "F-Droid: as without a school server"),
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
        shutil.rmtree(web.work, ignore_errors=True)
    return status


if __name__ == "__main__":
    sys.exit(main())
