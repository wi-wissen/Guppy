#!/usr/bin/env python3
"""What the blocks of the classroom do to apps and devices, not only whether they are set, and that a restart ends all.

    GUPPY_APK      the test build
    ANDROID_HOME   the Android SDK, for a stand-in of LocalSend
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator. The teacher is OpenSSH. The internet block has tests of its own (classroom.py, internet_block.py).
"""
import glob
import http.server
import os
import subprocess
import tempfile
import threading
import time

from tablet import APP, Teacher, adb, boot_count, check, end, find, on_top, reconnect, reset_done, said, say, school_key, set_up, shell, shot, state, tap, until

LOCALSEND, CHROME = "org.localsend.localsend_app", "com.android.chrome"
STARTED = f"{LOCALSEND}/android.app.Activity"
folder = tempfile.mkdtemp()
key = school_key(folder)


def note(text):
    print(f"note  {text}", flush=True)


def newest(pattern):
    return sorted(glob.glob(os.environ["ANDROID_HOME"] + pattern), key=lambda path: [int(n) for n in "".join(c if c.isdigit() else " " for c in path.split("/")[-2]).split()] or [0])[-1]


def stand_in():
    """An app of one empty page under the name of LocalSend."""
    manifest, bare, apk, store = (f"{folder}/{name}" for name in ("AndroidManifest.xml", "bare.apk", "localsend.apk", "debug.p12"))
    with open(manifest, "w", encoding="utf-8") as f:
        f.write(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{LOCALSEND}">
            <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34" />
            <application android:hasCode="false" android:label="LocalSend"><activity android:name="android.app.Activity" android:exported="true">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
            </activity></application></manifest>""")
    subprocess.run([newest("/build-tools/*/aapt2"), "link", "-o", bare, "--manifest", manifest, "-I", newest("/platforms/*/android.jar")], check=True)
    subprocess.run([newest("/build-tools/*/zipalign"), "-f", "4", bare, apk], check=True)
    subprocess.run(["keytool", "-genkeypair", "-keystore", store, "-storepass", "e2e-test", "-alias", "e2e", "-keyalg", "RSA", "-dname", "CN=e2e"],
                   check=True, stderr=subprocess.DEVNULL)
    subprocess.run([newest("/build-tools/*/apksigner"), "sign", "--ks", store, "--ks-pass", "pass:e2e-test", apk], check=True)
    return apk


class Web(http.server.BaseHTTPRequestHandler):
    """A website under every name. Writes down what was asked for."""
    asked = []

    def do_GET(self):
        Web.asked.append(self.headers.get("Host", "").split(":")[0] + self.path)
        self.send_response(200)
        self.send_header("Content-Type", "text/html")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(b"<title>e2e</title><h1>the website</h1>")

    def log_message(self, *_):
        pass


def arrives(site, seconds=20):
    """Opens a new page of the site in Chrome as a link would, and says whether the website was asked for it."""
    page = f"/{time.time():.2f}"
    shell(f"am start -a android.intent.action.VIEW -d 'http://{site}:{web.server_port}{page}' {CHROME}")
    return until(lambda: site + page in Web.asked, seconds)


def in_force(test, seconds=20):
    """Chrome takes a new filter while it runs. How long does it need?"""
    begin = time.monotonic()
    good = until(test, seconds)
    note(f"{'after' if good else 'not within'} {time.monotonic() - begin:.0f} s")
    return good


# --- The stick

def stick():
    """A virtual stick for Android: one public volume. Returns its state."""
    volumes = [line.split() for line in shell("sm list-volumes public").splitlines() if line.startswith("public")]
    return volumes[0][1] if volumes else ""


def plug():
    shell("sm set-virtual-disk true")
    found = []
    until(lambda: found.extend(line.strip() for line in shell("sm list-disks").splitlines() if line.startswith("disk:")) or found, 20)
    if found:
        shell(f"sm partition {found[0]} public")


def unplug():
    shell("sm set-virtual-disk false")
    until(lambda: not shell("sm list-disks").strip(), 20)


def opens_localsend():
    # Not right after the home key: Android may take that one later, and the start screen would cover the app.
    until(lambda: on_top("HomeActivity"), 5)
    shell(f"am start -n {STARTED}")
    return until(lambda: on_top(LOCALSEND + "/"), 5)


say("Before the setup")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
installed = adb("install", "-r", stand_in())
check("a stand-in for LocalSend", "Success" in installed, installed)
has_chrome = "package:" in shell(f"pm path {CHROME}")
browsers = shell("cmd package query-activities --brief -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.org | grep /")
note(f"Chrome: {'yes, ' + shell(f'dumpsys package {CHROME} | grep -m1 versionName').strip() if has_chrome else 'not on this image'}; browsers: {' '.join(browsers.split())}")
with open(key, encoding="utf-8") as f:
    private = f.read()
set_up({
    "device.json": {"room": "e2e", "number": "01"},
    "admin.json": {"password": "e2e-password"},
    "classroom.json": {"private_key": private},
}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())


def connect():
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(8):
        found = Teacher(key, "e2e-01")
        if until(lambda: found.state, 8):
            return found
        found.close()
    return found


teacher = connect()
if not check("the teacher is connected", teacher.state):
    end()


def block(name, on, **more):
    teacher.send(cmd=name, on=on, **more)
    return check(f"{name} {'blocked' if on else 'free'}", teacher.becomes(name, on), teacher.state)


say("LocalSend")
check("opens", opens_localsend(), shell("dumpsys activity activities | grep ResumedActivity"))
block("localsend", True)
time.sleep(2)
in_front = on_top(LOCALSEND + "/")
check("an open LocalSend is closed", not in_front, shell("dumpsys activity activities | grep ResumedActivity"))
shot("blocks-1-localsend")
check("and does not open again", not opens_localsend(), shell("dumpsys activity activities | grep ResumedActivity"))
block("localsend", False)
check("opens again afterwards", opens_localsend(), shell("dumpsys activity activities | grep ResumedActivity"))
shell("input keyevent HOME")

say("USB sticks")
plug()
if not check("a stick is usable", until(lambda: stick() == "mounted", 30), shell("sm list-disks; sm list-volumes")):
    note("the rest about sticks cannot be tested on this image")
else:
    teacher.send(cmd="storage", on=True)
    time.sleep(5)
    # Android refuses a stick only at the moment it comes, and no app can take one out.
    check("a stick that is in is not usable, or the tablet does not claim the block", stick() != "mounted" or not teacher.state.get("storage"),
          (stick(), teacher.state))
    unplug()
    check("without it the block is in force", teacher.becomes("storage", True), teacher.state)
    plug()
    time.sleep(8)
    check("and one that comes now is not either", stick() != "mounted", shell("sm list-volumes"))
    block("storage", False)
    unplug()
    plug()
    check("usable again afterwards", until(lambda: stick() == "mounted", 30), shell("sm list-volumes"))

say("Web filter")
web = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Web)
threading.Thread(target=web.serve_forever, daemon=True).start()
FREE, BLOCKED = "free.guppy-e2e.example.org", "blocked.guppy-e2e.example.org"
subprocess.run(["sudo", "-n", "sh", "-c", f"echo '10.0.2.2 {FREE} {BLOCKED}' >> /etc/hosts"], check=False)
note("the tablet looks the name up: " + shell(f"ping -c1 -W1 {FREE} | head -1").strip())
FILTER = {"mode": "block", "categories": [], "block": [BLOCKED], "allow": []}
if has_chrome:
    # Without the questions of the first start.
    shell(f"echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent {CHROME}")
    if check("Chrome opens the website", arrives(BLOCKED, 60), said()):
        block("webfilter", True, settings=FILTER)
        check("a blocked website is not asked any more", in_force(lambda: not arrives(BLOCKED, 4)) and not arrives(BLOCKED, 8), Web.asked[-6:])
        if find("No thanks"):  # Chrome asks about notifications
            tap("No thanks")
        check("Chrome says why", until(lambda: any("ERR_BLOCKED" in word or word.endswith("is blocked") for word in said()), 10), said())
        shot("blocks-2-webfilter")
        check("another one is", arrives(FREE))
        block("webfilter", True, settings={"mode": "allow", "categories": [], "block": [], "allow": [BLOCKED]})
        check("only allowed ones: another one is not", in_force(lambda: not arrives(FREE, 4)) and not arrives(FREE, 8), Web.asked[-6:])
        check("and the allowed one is", arrives(BLOCKED))
        block("webfilter", False)
        check("everything is open again", in_force(lambda: arrives(FREE, 4) and arrives(BLOCKED, 4)))
    shot("blocks-3-chrome")
others = [name.split("/")[0] for name in browsers.split() if "/" in name and not name.startswith(CHROME)]
block("webfilter", True, settings=FILTER)
for name in dict.fromkeys(others):
    paused = "suspended=true" in shell(f"dumpsys package {name} | grep -m1 'suspended='")
    check(f"{name}, which knows no filter, pauses", paused, shell(f"dumpsys package {name} | grep 'suspended='"))
block("webfilter", False)

say("A restart ends everything")
unplug()  # while a stick is in, the tablet does not claim the block
for name in ("internet", "localsend", "storage", "media", "webfilter"):
    block(name, True, **({"settings": FILTER} if name == "webfilter" else {}))
teacher.send(cmd="lock")
check("locked", teacher.becomes("locked", True), teacher.state)
boot = boot_count()
subprocess.run(["adb", "reboot"], check=False, timeout=60)
time.sleep(15)
adb("wait-for-device")
until(lambda: boot_count() > boot, 240)
reconnect(boot + 1)
check("the reset ran", until(reset_done, 240), state())
teacher = connect()
now = teacher.state
check("the tablet says that nothing is blocked", now and not any(now.get(name) for name in ("locked", "internet", "localsend", "storage", "media", "webfilter", "drives")), now)
check("no lock page", not state().get("locked_page"), state())
check("LocalSend opens", opens_localsend(), shell("dumpsys activity activities | grep ResumedActivity"))
rules = shell("dumpsys user | grep -A40 'Effective restrictions'")
check("the rules can be read", "no_factory_reset" in rules, rules)
check("no rule for USB is left", "no_physical_media" not in rules and "no_usb_file_transfer" not in rules, rules)
check("no VPN is left", "tun0" not in shell("ip -o link show"), shell("ip -o link show"))
check("no browser pauses", all("suspended=true" not in shell(f"dumpsys package {name} | grep -m1 'suspended='") for name in others))
if has_chrome:
    check("and Chrome opens everything", arrives(BLOCKED, 60), said())
crash = shell("logcat -d -b crash -v brief")
check("the app has not crashed", "wi_wissen" not in crash, crash[max(0, crash.find("wi_wissen") - 600):])
end()
