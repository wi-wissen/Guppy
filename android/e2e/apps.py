#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Installing and updating apps on an emulator: from a fixed address, from F-Droid, and Guppy itself.

    GUPPY_APK=… GUPPY_APK_NEXT=… apps.py        (after run.sh, or on a fresh emulator)

Prints "ok" and "FAIL" lines as run.sh does. Nothing is loaded from the internet: a proxy on this computer answers for
f-droid.org, for the address of Guppy's own updates and for *.example.org, with certificates of its own. The small apps
are made and signed here. Needs openssl, Java and the build tools and a platform of the Android SDK.
"""
import base64
import hashlib
import http.server
import json
import os
import pathlib
import re
import select
import shlex
import shutil
import socket
import ssl
import subprocess
import struct
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request
import zipfile
import zlib

APP = "io.github.wi_wissen.goldfish"
PORT = 8766
SDK = pathlib.Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
APK, NEXT = os.environ["GUPPY_APK"], os.environ["GUPPY_APK_NEXT"]
HERE = pathlib.Path(__file__).resolve().parent
UPDATES = re.search(r"^guppyUpdateBase=https://([^/\s]+)(\S*)", (HERE.parent / "gradle.properties").read_text(), re.M)
work = pathlib.Path(tempfile.mkdtemp(prefix="guppy-apps-"))
passed = failed = 0


def check(name, good, detail=""):
    global passed, failed
    passed += bool(good)
    failed += not good
    print(f"ok    {name}" if good else f"FAIL  {name}\n      {str(detail)[:2500]}", flush=True)
    return good


def run(*command, **more):
    return subprocess.run([str(it) for it in command], check=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, **more).stdout


# --- The apps

def newest(pattern):
    def number(path):
        return [int(it) for it in re.findall(r"\d+", str(path.relative_to(SDK)))]
    return max(SDK.glob(pattern), key=number)


def key(name):
    """A key for this run only, and the SHA-256 of its certificate."""
    store = work / f"{name}.p12"
    run("keytool", "-genkeypair", "-keystore", store, "-storetype", "PKCS12", "-storepass", "throwaway", "-alias", "key",
        "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "30", "-dname", f"CN={name}")
    return store, hashlib.sha256(subprocess.run(
        ["keytool", "-exportcert", "-keystore", str(store), "-storepass", "throwaway", "-alias", "key"],
        check=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL).stdout).hexdigest()


def sign(source, store):
    target = source.with_name(source.stem + "-" + store.stem + ".apk")
    run(newest("build-tools/*/apksigner"), "sign", "--ks", store, "--ks-pass", "pass:throwaway", "--out", target, source)
    return target.read_bytes()


def round_icon(size=192):
    """A PNG as apps had it before Android 8: a circle, clear around it."""
    lines = b"".join(b"\0" + b"".join(b"\x2e\x7d\x32\xff" if (x - size / 2) ** 2 + (y - size / 2) ** 2 < (size * 0.46) ** 2 else bytes(4)
                                      for x in range(size)) for y in range(size))
    def part(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
            + part(b"IDAT", zlib.compress(lines)) + part(b"IEND", b""))


def app(package, version, store, abi=None, icon=None, split=None):
    """An app without code; [abi]: as if it had code for this processor only; [icon]: on the start screen, with this PNG;
    [split]: only this part of the app."""
    folder = pathlib.Path(tempfile.mkdtemp(dir=work))
    look, page, more = "", "", []
    if icon:
        (folder / "res/drawable").mkdir(parents=True)
        (folder / "res/drawable/icon.png").write_bytes(icon)
        run(newest("build-tools/*/aapt2"), "compile", "-o", folder / "res.zip", "--dir", folder / "res")
        more = [folder / "res.zip"]
        look = 'android:icon="@drawable/icon" '
        page = ('<activity android:name="android.app.Activity" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/>'
                '<category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity>')
    (folder / "AndroidManifest.xml").write_text(
        f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}"{f' split="{split}"' if split else ''}>'
        f'<application {look}android:label="E2E" android:hasCode="false" android:extractNativeLibs="true">{page}</application></manifest>')
    run(newest("build-tools/*/aapt2"), "link", "-o", folder / "raw.apk", "-I", newest("platforms/android-*/android.jar"),
        "--manifest", folder / "AndroidManifest.xml", "--min-sdk-version", "30", "--target-sdk-version", "35",
        "--version-code", version, "--version-name", f"{version}.0", *more)
    with zipfile.ZipFile(folder / "raw.apk", "a") as apk:
        apk.writestr("assets/filler", os.urandom(200_000))
        if abi:
            apk.writestr(f"lib/{abi}/libe2e.so", b"\x7fELF" + bytes(60))
    run(newest("build-tools/*/zipalign"), "-p", "4", folder / "raw.apk", folder / "app.apk")
    return sign(folder / "app.apk", store)


# --- The servers

files, log, cut = {}, [], set()      # address → contents, or the text of another address it leads to; (address, answer); addresses whose answer breaks off
agents = []                          # (program, address, answer): "Guppy" is the tablet, "goldfish-os" a cache
offline = threading.Event()          # the internet is off
pause = [0]                          # seconds before an APK is sent


class Site(http.server.BaseHTTPRequestHandler):
    """What the sites answer, inside the encrypted connection."""
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def do_GET(self):
        address = f"https://{self.headers['Host']}{self.path}"
        data = files.get(address)
        if data is None:
            return self.answer(address, 404, b"")
        if isinstance(data, str) and data.startswith("https://"):
            return self.answer(address, 302, b"", Location=data)
        if self.path.endswith(".apk"):
            time.sleep(pause[0])
        mark = '"' + hashlib.sha256(data).hexdigest()[:16] + '"'
        if self.headers.get("If-None-Match") == mark:
            return self.answer(address, 304, b"", ETag=mark)
        part = re.fullmatch(r"bytes=(\d*)-(\d*)", self.headers.get("Range", ""))
        if part:
            start = int(part[1]) if part[1] else max(0, len(data) - int(part[2]))
            end = min(len(data), int(part[2]) + 1) if part[1] and part[2] else len(data)
            return self.answer(address, 206, data[start:end], Content_Range=f"bytes {start}-{end - 1}/{len(data)}")
        self.answer(address, 200, data, ETag=mark)

    do_HEAD = do_GET

    def answer(self, address, code, body, **headers):
        log.append((address, code))
        agents.append((self.headers.get("User-Agent"), address, code))
        self.send_response(code)
        for name, value in headers.items():
            self.send_header(name.replace("_", "-"), value)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if address in cut:
            body, self.close_connection = body[:len(body) // 2], True
        if self.command != "HEAD":
            self.wfile.write(body)


class Proxy(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_CONNECT(self):
        host, port = self.path.rsplit(":", 1)
        if offline.is_set():
            self.close_connection = True
            return self.send_error(502)
        if host in contexts:
            self.send_response(200)
            self.end_headers()
            try:
                with contexts[host].wrap_socket(self.connection, server_side=True) as inside:
                    Site(inside, self.client_address, self.server)
            except OSError:      # the tablet does not trust the certificate, or has gone
                log.append((f"https://{host}/", "no connection"))
        else:
            self.tunnel(host, int(port))
        self.close_connection = True

    def tunnel(self, host, port):
        """Everything else, for example Android's own look for the internet."""
        try:
            other = socket.create_connection((host, port), 15)
        except OSError:
            return self.send_error(502)
        self.send_response(200)
        self.end_headers()
        with other:
            ends = {self.connection: other, other: self.connection}
            while True:
                ready = select.select(list(ends), [], [], 60)[0]
                if not ready:
                    return
                for end in ready:
                    try:
                        data = end.recv(65536)
                        ends[end].sendall(data)
                    except OSError:
                        return
                    if not data:
                        return

    def do_GET(self):
        if offline.is_set():
            return self.send_error(502)
        try:
            with urllib.request.build_opener(urllib.request.ProxyHandler({})).open(self.path, timeout=15) as page:
                code, body = page.status, page.read()
        except urllib.error.HTTPError as error:
            code, body = error.code, b""
        except (OSError, ValueError):
            code, body = 502, b""
        self.send_response(code)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def authority(name):
    run("openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256", "-nodes", "-days", "30", "-subj", f"/CN={name}",
        "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign",
        "-keyout", work / f"{name}.key", "-out", work / f"{name}.crt")
    return name


def site(host, issuer):
    (work / "san").write_text(f"subjectAltName=DNS:{host}\nextendedKeyUsage=serverAuth\nbasicConstraints=CA:FALSE\n")
    run("openssl", "req", "-new", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256", "-nodes", "-subj", f"/CN={host}",
        "-keyout", work / "site.key", "-out", work / "site.csr")
    run("openssl", "x509", "-req", "-in", work / "site.csr", "-CA", work / f"{issuer}.crt", "-CAkey", work / f"{issuer}.key",
        "-CAcreateserial", "-days", "20", "-extfile", work / "san", "-out", work / "site.crt")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(work / "site.crt", work / "site.key")
    return context


# --- The tablet

def adb(*args, timeout=120, **more):
    try:
        done = subprocess.run(["adb", *map(str, args)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout, **more)
    except subprocess.TimeoutExpired:
        return "(adb does not answer)"
    return done.stdout.decode(errors="replace").replace("\r", "")


def shell(command):
    return adb("shell", command)


def hook(receiver, command, **extras):
    words = ["am", "broadcast", "-n", f"{APP}/.{receiver}", "--es", "do", command]
    for name, value in extras.items():
        words += ["--es", name, value]
    text = shell(" ".join(map(shlex.quote, words)))
    return text[text.index('data="') + 6:text.rindex('"')] if 'data="' in text else text


def asked(receiver, command):
    try:
        return json.loads(hook(receiver, command))
    except ValueError:
        return {}


def until(condition, seconds):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if condition():
            return True
        time.sleep(2)
    return False


def reconnected():
    """The app locks USB debugging after the setup and at every start; the test build opens it again after some seconds."""
    for _ in range(5):
        if until(lambda: asked("E2eReceiver", "state").get("usb_opened"), 25):
            adb("root")
            time.sleep(2)
            return True
        adb("kill-server")      # it keeps the dead connection
        adb("start-server")
    return check("the emulator answers again", False, adb("devices"))


def installed(package):
    found = re.search(r"versionCode=(\d+)", shell(f"dumpsys package {package}"))
    return int(found[1]) if found else None


def results(expected, seconds=180, first=False):
    """Waits for the end of the search. [expected]: package → result (or several possible ones), installed version. [first]:
    right after the setup, when the network still changes and the app repeats what it could not reach."""
    state = {}

    def done():
        state.clear()
        state.update(asked("E2eAppsReceiver", "state"))
        if state.get("running") is not False or not set(expected) <= set(state["results"]):
            return False
        return not first or all(state["results"][it] != "NO_CONNECTION" for it, wanted in expected.items() if wanted[0] != "NO_CONNECTION")

    if not check("the search for updates ends", until(done, seconds), state):
        return
    as_expected = True
    for package, (result, version, meaning) in expected.items():
        now = state["results"].get(package), installed(package)
        possible = (result,) if isinstance(result, str) else result
        good = check(meaning, now[0] in possible and now[1] == version, f"{package}: {now}, expected {(result, version)}")
        as_expected = as_expected and good
    if not as_expected:  # later the log is too long: was it the app, or did the network change meanwhile?
        lines = shell("logcat -d -v time -s Guppy:* ConnectivityService:* WifiService:* WifiClientModeImpl:* NetworkMonitor:* | tail -60")
        print("".join(f"      > {line[:220]}\n" for line in lines.splitlines()), flush=True)


def search():
    log.clear()
    hook("E2eAppsReceiver", "check")
    time.sleep(1)


def publish(address, package, version, contents):
    """As f-droid.org lists the versions of an app: one suggested version, a file for each processor."""
    files[f"https://f-droid.org/api/v1/packages/{package}"] = json.dumps({
        "packageName": package, "suggestedVersionCode": version,
        "packages": [{"versionName": address, "versionCode": code} for code in sorted(contents, reverse=True)]}).encode()
    for code, data in contents.items():
        if data:
            files[f"https://f-droid.org/repo/{package}_{code}.apk"] = data


BASE = f"https://{UPDATES[1]}{UPDATES[2]}"


def offer(contents, digest=None):
    files[f"{BASE}/guppy.apk"] = contents
    files[f"{BASE}/stable.json"] = json.dumps({
        "version_code": 2, "url": f"{BASE}/guppy.apk", "sha256": digest or hashlib.sha256(contents).hexdigest()}).encode()


maker, maker_signer = key("maker")
other, other_signer = key("other")
contexts = {}
good, forged, damaged, renamed, missing, broken, unknown = (
    f"org.example.e2e.{it}" for it in ("good", "forged", "damaged", "renamed", "missing", "broken", "unknown"))
free = "org.example.e2e.free"
HOST = "https://downloads.example.org"


def set_up(apps, room="apps", **more):
    """The tablet as the web installer leaves it, with [more] in its android.json."""
    adb("wait-for-device")
    adb("root")
    time.sleep(2)
    adb("wait-for-device")
    adb("uninstall", APP)
    for package in (good, forged, damaged, renamed, missing, broken, unknown, free):
        adb("uninstall", package)
    answer = adb("install", "-r", APK, timeout=180)
    if not check("Guppy is installed", "Success" in answer, answer):
        return False
    said = []
    owner = until(lambda: said.append(shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver")) or "Success" in said[-1], 60)
    if not check("device owner", owner, said[-1:]):
        return False
    for right in ("PROJECT_MEDIA", "MANAGE_EXTERNAL_STORAGE"):
        shell(f"cmd appops set {APP} {right} allow")
    shell(f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS; cmd notification allow_listener {APP}/.notices.NoticeListener")
    authorities = base64.b64encode((work / "trusted.crt").read_bytes()).decode()
    answer = hook("E2eAppsReceiver", "trust", certificate=authorities)
    check("the test build accepts the test server", answer == "ok", answer)
    shell(f"settings put global http_proxy 10.0.2.2:{PORT}")
    for name, content in {
        "device.json": {"version": 1, "room": room, "number": "01"},
        "admin.json": {"version": 1, "password": "e2e-password", "root_password": "e2e-main-password"},
        "network.json": {"version": 1, "wifi": {"ssid": "AndroidWifi", "password": ""}},
        "android.json": {"version": 1, "apps": apps, **more},
    }.items():
        adb("shell", f"content write --uri content://{APP}.setup/{name}", input=json.dumps(content).encode())
    hook("E2eReceiver", "keep_usb")
    answer = shell(f"am broadcast -n {APP}/.setup.FinishReceiver")
    if not check("the setup is accepted", "result=1" in answer, answer):
        return False
    return reconnected()


def tests():
    fixed = [{"package": it, "source": f"{HOST}/{it}.apk", "signer": maker_signer} for it in (good, forged, damaged, renamed, missing, broken)]
    fixed.append({"package": unknown, "source": f"https://untrusted.example.org/{unknown}.apk", "signer": maker_signer})
    if not set_up([*fixed, {"package": free, "source": "fdroid"}]):
        return

    print("\n== Apps, right after the setup", flush=True)
    results({
        good: ("UPDATED", 1, "an app from a fixed address is installed"),
        forged: ("WRONG_SIGNER", None, "one with another signature than android.json names is not"),
        damaged: ("DAMAGED", None, "one that was changed after signing is not"),
        renamed: ("WRONG_PACKAGE", None, "one with another name is not"),
        missing: ("NOT_FOUND", None, "one that does not exist is reported"),
        broken: ("NO_CONNECTION", None, "one that breaks off is not installed"),
        unknown: ("NO_CONNECTION", None, "nothing is loaded from a server with an unknown certificate"),
        free: ("UPDATED", 2, "F-Droid: the newest version for this processor is installed"),
        APP: ("CURRENT", 1, "no version of Guppy is released: nothing happens"),
    }, 300, first=True)
    top = shell("dumpsys activity activities | grep -E 'ResumedActivity' | head -3")
    check("without a question on the screen", APP in top and "packageinstaller" not in top, top)

    # One of them has a round icon from before Android 8, the others are those of the image.
    shapes = asked("E2eAppsReceiver", "icons")
    check("the app with a round icon is on the start screen", good in shapes, shapes)
    check("every app has the same outline there", len(shapes) > 3 and all(count <= 150 for count in shapes.values()), shapes)

    print("\n== Nothing new", flush=True)
    search()
    results({good: ("CURRENT", 1, "fixed address: the same version stays"), free: ("CURRENT", 2, "F-Droid: the same version stays")})
    answers = [code for address, code in log if address == f"{HOST}/{good}.apk"]
    check("and is not loaded again", answers == [304], answers)
    # Of the build for another processor the app reads the table of contents each time (206), not the file.
    whole = [it for it in log if it[0].startswith("https://f-droid.org/repo/") and it[1] == 200]
    check("nor from F-Droid", not whole, whole)

    print("\n== New versions", flush=True)
    files[f"{HOST}/{good}.apk"] = app(good, 2, maker)
    publish("3.0", free, 4, {4: app(free, 4, other)})
    following = pathlib.Path(NEXT).read_bytes()
    offer(following, digest="0" * 64)
    search()
    results({
        good: ("UPDATED", 2, "fixed address: the new version is installed"),
        free: ("WRONG_SIGNER", 2, "F-Droid: a new version by somebody else is not"),
        APP: ("DAMAGED", 1, "Guppy itself: not with a wrong checksum"),
    })

    files[f"{HOST}/{good}.apk"] = app(good, 1, maker)
    copy = work / "guppy.apk"
    copy.write_bytes(following)
    offer(sign(copy, other))
    search()
    results({
        good: ("OLDER", 2, "an older version does not replace a newer one"),
        APP: ("WRONG_SIGNER", 1, "Guppy itself: not with the signature of somebody else"),
    })

    print("\n== By itself, while nobody uses the tablet", flush=True)

    def looked():
        return any(address == f"{HOST}/{good}.apk" for address, _ in log)
    trigger = "am broadcast -a com.android.server.ACTION_TRIGGER_IDLE"  # Android's own signal after an hour of rest
    jobs = shell("dumpsys jobscheduler | grep -A40 'JOB.*LookService'")
    check("two looks are planned", jobs.count("JOB #") >= 2, jobs[:1500])
    hook("E2eAppsReceiver", "a_day_later")
    log.clear()
    shell(f"dumpsys battery set ac 1; dumpsys battery set level 95; {trigger}")
    check("not with the screen on", not until(looked, 10), log)
    shell(f"input keyevent SLEEP; dumpsys battery unplug; sleep 2; {trigger}")
    check("not on battery", not until(looked, 10), log)
    # Below 90 % Android calls it charging only a quarter of an hour after the level has begun to rise.
    shell("dumpsys battery set ac 1; dumpsys battery set level 95")
    check("on the charger it looks", until(looked, 180), shell("dumpsys jobscheduler | grep -A40 'JOB.*LookService'")[:2500])
    shell("input keyevent WAKEUP; dumpsys battery reset")
    until(lambda: asked("E2eAppsReceiver", "status").get("running") is False, 120)

    print("\n== Guppy updates itself", flush=True)
    offer(following)
    search()
    check("the new version runs", until(lambda: asked("E2eReceiver", "state").get("version") == 2, 180), asked("E2eReceiver", "state"))
    if not reconnected():
        return
    state = asked("E2eReceiver", "state")
    check("still device owner, with its configuration", (state.get("owner"), state.get("name")) == (True, "apps-01"), state)
    check("the apps are still there", (installed(good), installed(free)) == (2, 2), (installed(good), installed(free)))

    def locked():
        return "no_install_apps" not in asked("E2eReceiver", "state").get("missing_rules", ["no_install_apps"])
    check("nobody else can install anything", until(locked, 60), asked("E2eReceiver", "state"))
    (work / "by-hand.apk").write_bytes(app(forged, 1, maker))
    answer = adb("install", work / "by-hand.apk")
    check("not even over USB", "Success" not in answer and installed(forged) is None, answer)
    crash = shell("logcat -d -b crash -v brief")
    check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])


def internet():
    """The sites of this test and the proxy that leads to them."""
    authority("trusted")
    authority("stranger")
    contexts.update({it: site(it, "trusted") for it in ("downloads.example.org", "f-droid.org", "github.com", UPDATES[1])})
    contexts["untrusted.example.org"] = site("untrusted.example.org", "stranger")
    http.server.ThreadingHTTPServer.daemon_threads = True
    proxy = http.server.ThreadingHTTPServer(("0.0.0.0", PORT), Proxy)
    threading.Thread(target=proxy.serve_forever, daemon=True).start()


def end(title, name, complete):
    """Gives the tablet back and says how it went."""
    shell("settings put global http_proxy :0")
    (out / name).write_text(adb("logcat", "-d", timeout=180))
    if failed:
        print("".join(f"      > {line}\n" for line in (out / name).read_text().splitlines()
                      if any(it in line for it in ("Guppy", "AndroidRuntime", "PackageInstaller")))[-5000:])
        print("      requests:", agents[-30:])
    hook("E2eReceiver", "remove")
    time.sleep(3)
    for package in (good, free):
        adb("uninstall", package)
    print(f"\n{title}: {passed} checks passed, {failed} failed" + ("" if complete else "\nFAIL  the test did not get to its end"), flush=True)
    return 0 if complete and not failed else 1


out = pathlib.Path(os.environ.get("GUPPY_OUT", work))


def main():
    print("\n== Installing apps", flush=True)
    complete, status = False, 1
    try:
        internet()
        files[f"{HOST}/{good}.apk"] = app(good, 1, maker, icon=round_icon())
        files[f"{HOST}/{forged}.apk"] = app(forged, 1, other)
        changed = bytearray(app(damaged, 1, maker))
        changed[len(changed) // 2] ^= 1
        files[f"{HOST}/{damaged}.apk"] = bytes(changed)
        files[f"{HOST}/{renamed}.apk"] = app(f"{renamed}.other", 1, maker)
        files[f"{HOST}/{broken}.apk"] = app(broken, 1, maker)
        cut.add(f"{HOST}/{broken}.apk")
        files[f"https://untrusted.example.org/{unknown}.apk"] = app(unknown, 1, maker)
        # Two builds of one version: the one with the higher number is for another processor.
        publish("2.0", free, 3, {3: app(free, 3, maker, "mips64"), 2: app(free, 2, maker, "x86_64")})
        if "--serve" in sys.argv:       # for a look with curl
            print(work, flush=True)
            time.sleep(3600)
        tests()
        complete = True
    finally:
        if "--serve" not in sys.argv:
            status = end("Installing apps", "logcat-apps.txt", complete)
        shutil.rmtree(work, ignore_errors=True)
    return status


if __name__ == "__main__":
    sys.exit(main())
