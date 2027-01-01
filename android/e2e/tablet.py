"""What the emulator tests in Python have in common: the tablet behind adb, and a teacher with OpenSSH."""
import functools
import glob
import json
import os
import re
import struct
import subprocess
import sys
import tempfile
import threading
import time
import xml.etree.ElementTree

from frozen import report

APP = "io.github.wi_wissen.goldfish"
OUT = os.environ.get("GUPPY_OUT", "e2e-out")
os.makedirs(OUT, exist_ok=True)
counts = {True: 0, False: 0}


def say(text):
    print(f"\n== {text}", flush=True)


def check(name, good, detail=""):
    counts[bool(good)] += 1
    print(f"ok    {name}" if good else f"FAIL  {name}" + (f"\n      {str(detail)[:2500]}" if detail else ""), flush=True)
    if not good and counts[False] <= 3:
        # Everything Android has written down, also which page came when (events), as long as it still has it.
        with open(os.path.join(OUT, f"failed-{counts[False]}-logcat.txt"), "wb") as f:
            f.write(adb("logcat", "-d", "-b", "all", "-v", "threadtime", raw=True))
    return bool(good)


def end():
    """The last call of a test: only who gets here has done everything."""
    if "reason=6 (ANR)" in shell(f"dumpsys activity exit-info {APP}"):
        root()  # says nothing where that is closed by now
        trace = shell('newest=$(ls -t /data/anr/anr_* 2>/dev/null | head -1); [ -n "$newest" ] && cat "$newest"')
        check("the app has not stood still", False)
        print("\n".join("      @ " + line for line in report(trace, APP)), flush=True)
    print(f"\n{counts[True]} checks passed, {counts[False]} failed (API {shell('getprop ro.build.version.sdk').strip()})", flush=True)
    os._exit(1 if counts[False] else 0)


def give_up(name, detail=""):
    check(name, False, detail)
    print(shell("logcat -d -v time -s Guppy:* GuppyE2e:* AndroidRuntime:E ActivityTaskManager:I | tail -40"))
    shot("gave-up")
    end()


# --- The tablet

def adb(*args, raw=False, data=None):
    try:
        done = subprocess.run(["adb", *args], input=data, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
    except subprocess.TimeoutExpired:
        return b"" if raw else ""
    return done.stdout if raw else done.stdout.decode(errors="replace").replace("\r", "")


def shell(command):
    return adb("shell", command)


def hook(command, extras=""):
    """The receiver of the test build."""
    text = shell(f"am broadcast -n {APP}/.E2eReceiver --es do {command} {extras}")
    found = re.search(r'result=1, data="(.*)"', text, re.S)
    return found.group(1) if found else ""


def state():
    try:
        return json.loads(hook("state"))
    except ValueError:
        return {}


def until(condition, seconds=20):
    end_of_wait = time.monotonic() + seconds
    while True:
        if condition():
            return True
        if time.monotonic() > end_of_wait:
            return False
        time.sleep(0.5)


def windows(kind=""):
    """The windows of Guppy above everything, or those of one kind (note, picture, cover, card, top, marks, tab, sheet, see
    ClassroomOverlay and TopPanel): name, display, and left, top, right, bottom."""
    found = []
    for window in re.split(r"(?m)^  Window #", shell("dumpsys window windows"))[1:]:
        name = re.search(r" Guppy ([^}]*)\}", window.splitlines()[0])
        display = re.search(r"mDisplayId=(\d+)", window)
        frame = re.search(r"[ m][fF]rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", window)
        if name and name[1].startswith(kind) and display and frame:
            found.append((name[1], display[1], tuple(map(int, frame.groups()))))
    return found


def shade():
    """Android's own notifications or quick settings are open."""
    return "NotificationShade" in shell("dumpsys window | grep mCurrentFocus")


def on_top(name):
    lines = [line for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line]
    return any(name in line for line in lines[:1])


def root():
    adb("root")
    time.sleep(2)
    adb("wait-for-device")


def reconnect(boot):
    """The app closes USB debugging after the setup and after every start; the hook in the test build opens it again."""
    def closed_and_open():
        return state().get("usb", "").startswith(f"boot={boot} ")
    if not until(closed_and_open, 90):
        adb("kill-server")  # it sometimes keeps a dead connection
        if not until(closed_and_open, 90):
            give_up("the emulator answers again", adb("devices"))
    root()


def boot_count():
    count = shell("settings get global boot_count").strip()
    return int(count) if count.isdigit() else 0  # not up yet


def reset_done():
    now = state()
    return now.get("resetting") is False and (now.get("reset_boot") == now.get("boot"))


def own_address():
    """Where the tablet is in the network it shares with this computer (network.sh)."""
    found = re.search(r"inet (10\.0\.2\.\d+)/", shell("ip -4 -o addr show dev eth0"))
    return found and found.group(1)


def newest(pattern):
    """The newest of what the Android SDK has of [pattern], for example "build-tools/*/aapt2"."""
    return max(glob.glob(f"{os.environ['ANDROID_HOME']}/{pattern}"), key=lambda path: [int(n) for n in re.findall(r"\d+", path)])


def build_app(folder, package, manifest, source):
    """A small app out of the Java files below [source], signed with a key of its own. [manifest]: what is inside <manifest>."""
    raw, apk, store = (os.path.join(folder, package + end) for end in (".raw.apk", ".apk", ".p12"))
    with open(os.path.join(folder, "AndroidManifest.xml"), "w", encoding="utf-8") as f:
        f.write(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}">'
                f'<uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34" />{manifest}</manifest>')
    android = newest("platforms/*/android.jar")
    classes = os.path.join(folder, "classes")
    run = functools.partial(subprocess.run, check=True, stderr=subprocess.PIPE)
    run(["javac", "-nowarn", "--release", "11", "-classpath", android, "-d", classes, *glob.glob(source + "/**/*.java", recursive=True)])
    run([newest("build-tools/*/d8"), "--min-api", "30", "--lib", android, "--output", folder, *glob.glob(classes + "/**/*.class", recursive=True)])
    run([newest("build-tools/*/aapt2"), "link", "-o", raw, "--manifest", f.name, "-I", android])
    run(["zip", "-qj", raw, os.path.join(folder, "classes.dex")])
    run([newest("build-tools/*/zipalign"), "-f", "4", raw, apk])
    run(["keytool", "-genkeypair", "-keystore", store, "-storepass", "e2e-test", "-alias", "e2e", "-keyalg", "RSA", "-dname", "CN=e2e"])
    run([newest("build-tools/*/apksigner"), "sign", "--ks", store, "--ks-pass", "pass:e2e-test", apk])
    return apk


def applied():
    """After new settings: they lock USB debugging again, and the test build opens it after some seconds."""
    def open_again():
        return (state().get("usb_opened") or 0) > 0
    for _ in range(4):
        if until(open_again, 25):
            return root()
        adb("kill-server")  # it keeps the dead connection
    give_up("the emulator answers again", adb("devices"))


def browsers():
    """The apps that open a website. Right after the boot Android can still name none, so an empty answer is asked again:
    a test that goes on with it finds no browser anywhere, whatever happens."""
    began, found = time.monotonic(), set()
    until(lambda: found.update(re.findall(r"^\s*([\w.]+)/", shell(
        "cmd package query-activities --brief -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.org"), re.M)) or found, 90)
    print(f"note  browsers: {' '.join(sorted(found)) or 'none'}, after {time.monotonic() - began:.0f} s", flush=True)
    return found


def standard_without(*kept):
    """What android.json has to "remove" so that only these of the standard list stay. Otherwise a new app of the list comes in
    the middle of a test, and the tablet resets once more by itself."""
    models = os.path.join(os.path.dirname(__file__), "../config/src/main/kotlin/io/github/wi_wissen/goldfish/config/Models.kt")
    with open(models, encoding="utf-8") as f:
        names = re.findall(  # those only on request are written differently and stay out
            r'\("([\w-]+)"\)', re.search(r"enum class StandardApp\b.*?\n}", f.read(), re.S)[0])
    assert set(kept) <= set(names), names
    return [name for name in names if name not in kept]


def set_up(files, apk, standard=False):
    """The setup over USB with [files], name to content, up to the start screen. A fresh emulator. [standard]: with the apps
    every school gets."""
    adb("wait-for-device")
    until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
    root()
    if "Success" not in adb("install", "-r", apk):
        give_up("the APK installs")
    # Android 16 speaks of accounts that do not exist until it has looked for them.
    said = []
    if not until(lambda: said.append(shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver")) or "Success" in said[-1], 120):
        give_up("device owner", said[-1])
    shell(f"cmd appops set {APP} PROJECT_MEDIA allow; cmd appops set {APP} MANAGE_EXTERNAL_STORAGE allow; "
          f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS; cmd notification allow_listener {APP}/.notices.NoticeListener")
    # Else not the ten apps of the standard list, loaded from the internet in the middle of a test.
    android = files.get("android.json", {})
    if not standard and not {"apps", "add", "remove", "extra"} & set(android):
        files = {**files, "android.json": {**android, "apps": []}}
    for name, content in files.items():
        adb("shell", f"content write --uri content://{APP}.setup/{name}", data=json.dumps({"version": 1, **content}).encode())
    hook("keep_usb")
    boot = boot_count()
    answer = shell(f"am broadcast -n {APP}/.setup.FinishReceiver")
    if not check("the setup is accepted", "result=1" in answer, answer):
        end()
    time.sleep(5)
    reconnect(boot)


# --- The screen

def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", raw=True))


class Picture:
    """What is on the screen now."""

    def __init__(self):
        data = adb("exec-out", "screencap", raw=True)
        self.width, self.height = struct.unpack("<II", data[:8])
        self.data = data[len(data) - self.width * self.height * 4:]

    def at(self, x, y):
        start = (int(y) * self.width + int(x)) * 4
        return tuple(self.data[start:start + 3])


def close(a, b, by=40):
    return len(a) == len(b) and all(abs(x - y) <= by for x, y in zip(a, b))


class Node:
    def __init__(self, node):
        self.clickable = node.get("clickable") == "true"
        self.words = {part.strip() for key in ("text", "content-desc") for part in [node.get(key), *node.get(key).split(",")]} - {""}
        self.checked = node.get("checked") == "true"
        self.left, self.top, self.right, self.bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
        self.x, self.y = (self.left + self.right) // 2, (self.top + self.bottom) // 2


def nodes():
    """Everything the page says about itself. A page that never rests gives nothing."""
    text = shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null; cat /sdcard/ui.xml; rm -f /sdcard/ui.xml")
    try:
        return [Node(node) for node in xml.etree.ElementTree.fromstring(text[text.index("<?xml"):]).iter("node")]
    except (ValueError, xml.etree.ElementTree.ParseError):
        return []


def find(*texts):
    return next((node for node in nodes() if any(text in node.words for text in texts)), None)


def sees(*texts, seconds=20):
    return until(lambda: find(*texts), seconds)


def said():
    """All words on the page. While something moves Android gives nothing, so it is asked again."""
    found = []
    until(lambda: found.append(nodes()) or found[-1], 5)
    return sorted(set().union(*(node.words for node in found[-1]), set()))


def sign_in_admin(password="e2e-password"):
    """Types the password into the device setup, as a person does, who waits for the keyboard. While it is still
    starting, Android can lose what is typed."""
    until(lambda: "mInputShown=true" in shell("dumpsys input_method"), 10)
    time.sleep(1)
    shell(f"input text {password}; input keyevent ENTER")


def tap(text, seconds=20):
    found = []
    until(lambda: found.append(find(text)) or found[-1], seconds)
    if not found[-1]:
        return check(f'"{text}" is on the screen', False, said())
    shell(f"input tap {found[-1].x} {found[-1].y}")
    time.sleep(1)
    return True


# --- A teacher with OpenSSH, as Goldfish OS connects

class Teacher:
    """The connection for commands to [device] at [port] of [address]: the newest state."""

    def __init__(self, key, device, address="127.0.0.1", port=47100):
        with tempfile.NamedTemporaryFile("w", suffix=".known_hosts", delete=False) as known, open(key + ".pub", encoding="utf-8") as public:
            known.write("@cert-authority * " + public.read())
        self.state = {}
        self.icons = {}  # package or address: pixels
        self.pictures = 0
        self.picture = b""  # the newest one, as WebP
        self.asleep = False
        self.process = subprocess.Popen(
            ["ssh", "-T", "-p", str(port), "-i", key, "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes",
             "-o", f"HostKeyAlias={device}", "-o", f"UserKnownHostsFile={known.name}", "-o", "GlobalKnownHostsFile=/dev/null",
             "-o", "StrictHostKeyChecking=yes", "-o", "HostKeyAlgorithms=ssh-ed25519-cert-v01@openssh.com",
             f"goldfish-classroom@{address}"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=sys.stderr)
        threading.Thread(target=self.read, daemon=True).start()
        self.send(cmd="pictures", on=False)

    def read(self):
        while line := self.process.stdout.readline():
            header = json.loads(line)
            data = self.process.stdout.read(header.get("size", 0))
            if header.get("type") == "frame":
                self.pictures, self.picture = self.pictures + 1, data
            if header.get("type") == "sleep":
                self.asleep = True
            if header.get("type") == "state":
                self.state = header
            if header.get("type") == "icon":
                self.icons[header.get("package") or header.get("address")] = data

    def send(self, **message):
        self.process.stdin.write(json.dumps(message).encode() + b"\n")
        self.process.stdin.flush()

    def becomes(self, key, value, seconds=20):
        return until(lambda: self.state.get(key) == value, seconds)

    def close(self):
        self.process.kill()


def school_key(folder):
    """A key for this test only. Returns its file."""
    path = os.path.join(folder, "school")
    subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "goldfish-classroom", "-f", path], check=True)
    return path
