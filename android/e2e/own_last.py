#!/usr/bin/env python3
"""Trial: what a device owner can do alone, without an accessibility service and without a notification listener."""
import base64, os, re, struct, time, traceback, xml.etree.ElementTree, zlib
import apps, rec_apps
from apps import GUEST, OTHER, OWNER
from tablet import Picture, adb, end, shell, until

API = int(os.environ["GUPPY_API"])
INFO, NOTES, HOME, RECENTS, POWER, GUARD, BLOCK = (1 << n for n in range(7))
FULL = INFO | NOTES | HOME | RECENTS | POWER
SETTINGS = "com.android.settings"


def look(name):
    picture = Picture()
    step = 1 if picture.height < 100 else max(1, picture.width // 640)
    rows = b"".join(b"\0" + b"".join(bytes(picture.at(x, y)) for x in range(0, picture.width - step, step)) for y in range(0, picture.height - step, step))
    width = len(range(0, picture.width - step, step))
    part = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    data = b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", width, len(rows) // (width * 3 + 1), 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows, 9)) + part(b"IEND", b"")
    text = base64.b64encode(data).decode()
    print(f"PICTURE {name}", flush=True)
    for at in range(0, len(text), 4000):
        print("PIX " + text[at:at + 4000], flush=True)


def tell(*it): print("SEEN", *it, flush=True)


def do(what, arg="", n=0):
    quoted = f"--es arg '{arg}'" if arg else ""
    text = shell(f"am broadcast -n '{OWNER}/{OWNER}.Main$Do' --es do {what} {quoted} --ei n {n}")
    found = re.search(r'result=1, data="(.*)"', text, re.S)
    return found.group(1) if found else "NO ANSWER " + text[-200:]


def top():
    line = next((it for it in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in it), "")
    window = next((it for it in shell("dumpsys window | grep mCurrentFocus").splitlines()), "")
    short = lambda text: (re.findall(r"[\w.]+/[\w.$]+|NotificationShade|StatusBar|PopupWindow:\w+", text) or [text.strip()[-60:]])[0]
    return f"{short(line)} | focus {short(window)}"


def parts():
    text = shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml")
    try:
        return list(xml.etree.ElementTree.fromstring(text[text.index("<?xml"):]).iter("node"))
    except (ValueError, xml.etree.ElementTree.ParseError):
        return []


def words(limit=60):
    return [it for it in dict.fromkeys(w.strip().replace("\n", " ")[:60] for n in parts() for w in (n.get("text", ""), n.get("content-desc", ""))) if it][:limit]


def middle(node):
    a, b, c, d = map(int, re.findall(r"\d+", node.get("bounds")))
    return (a + c) // 2, (b + d) // 2


def home():
    shell("cmd statusbar collapse"); shell("input keyevent KEYCODE_HOME"); time.sleep(1.5)


def step(name):
    def run(action):
        print(f"\n== {name}", flush=True)
        try:
            action()
        except Exception:
            print("BROKEN", name, traceback.format_exc()[-900:], flush=True)
        shell("cmd statusbar collapse")
    return run


guest = lambda go="": (shell(f"am start -f 0x10008000 -n {GUEST}/{GUEST}.Main {go}"), time.sleep(3))
adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180); time.sleep(5)
shell("svc power stayon true; wm dismiss-keyguard; settings put system screen_off_timeout 1800000")
for apk in (rec_apps.owner(), apps.guest(GUEST), apps.guest(OTHER)):
    said = adb("install", "-r", apk); print("INSTALL", said.strip()[-300:], flush=True)
    if "Success" not in said: raise SystemExit("not installed")
print("OWNER", shell(f"dpm set-device-owner '{OWNER}/{OWNER}.Main$Admin' 2>&1").strip()[:200], flush=True)
do("home"); shell("input keyevent KEYCODE_HOME"); time.sleep(3)


def strip(name):
    """The bar at the top as it is, point by point."""
    global Picture
    whole = Picture(); part = type("Part", (), {})(); part.width, part.height = whole.width, 70; part.at = whole.at
    kept, Picture = Picture, lambda: part
    try: look(name)
    finally: Picture = kept


def left(): return sorted(set(re.findall(r"NotificationRecord\(.*?pkg=org\.example\.owner.*?id=(1\d\d)", shell("dumpsys notification --noredact"))))


def find(pattern): return next((n for n in parts() if re.search(pattern, ((n.get("text") or "") + " " + (n.get("content-desc") or "")).strip(), re.I)), None)


def lock(on):
    do("pin", n=0); home()
    if on: do("packages", f"{OWNER},{GUEST}"); do("features", n=FULL); do("pin", n=1); home(); until(lambda: do("mode") == "1", 10)


@step("a. Locks swiped")
def icons():
    if API >= 33: shell(f"pm grant {OWNER} android.permission.POST_NOTIFICATIONS")
    lock(True)
    do("locks", "own", 3); shell("cmd statusbar expand-notifications"); time.sleep(2); tell("in the shade", words(40)); look("locks in the shade"); before = left()
    for way in (1, -1):
        node = find("Lock 1$")
        if node is None: tell("lock 1 not seen"); break
        x, y = middle(node); shell(f"input swipe {x} {y} {x + way * 900} {y} 200"); time.sleep(2); tell("swiped", way, before, "->", left())
    node = find("clear all")
    if node is not None: shell("input tap %d %d" % middle(node)); time.sleep(2)
    tell("clear all", node is not None, before, "->", left()); shell("cmd statusbar collapse")
    lock(False); shell("cmd statusbar expand-notifications"); time.sleep(2); node = find("Lock 1$")
    if node is not None: x, y = middle(node); shell(f"input swipe {x} {y} {x + 900} {y} 200"); time.sleep(2)
    tell("without lock task swiped", node is not None, "->", left()); do("locks", n=0)


OURS = "rotation,dark,flashlight,custom(org.example.owner/.Main$Tile)"
kept = lambda: shell("settings get secure sysui_qs_tiles").strip()


def panel(name):
    shell("cmd statusbar collapse"); time.sleep(1); shell("cmd statusbar expand-settings"); time.sleep(3)
    tell(name, "| setting", kept(), "| panel", [(n.get("content-desc") or n.get("text")).replace("\n", " ")[:50] for n in parts() if n.get("clickable") == "true" and (n.get("content-desc") or n.get("text"))]); look(name)



@step("b. Tiles by the command of the cable")
def command():
    lock(False); say = lambda: shell(f"cmd statusbar set-tiles '{OURS}' 2>&1").strip()[:200]
    tell("command", say()); time.sleep(3); panel("tiles by command"); node = find("edit")
    if node is not None:
        shell("input tap %d %d" % middle(node)); time.sleep(3); look("edit after command"); reset = find("^reset$")
        if reset is not None: shell("input tap %d %d" % middle(reset)); time.sleep(2)
        tell("reset by a pupil", reset is not None, kept()); shell("input keyevent KEYCODE_BACK"); shell("input keyevent KEYCODE_BACK")
    tell("command again", say()); time.sleep(3)


@step("2. A restart while Android's settings are hidden")
def hidden():
    lock(True); do("auto", n=1); tell(do("hide", SETTINGS, 1), "tiles", kept()); time.sleep(3); began = time.time(); adb("reboot"); time.sleep(20); adb("wait-for-device")
    tell("booted", until(lambda: shell("getprop sys.boot_completed").strip() == "1", 300), round(time.time() - began), "s"); time.sleep(40)
    tell("in front", top(), "mode", do("mode"), do("hide", SETTINGS, 1), "tiles", kept()); look("restart with hidden settings"); guest(); tell("app", top())
    tell("network", shell("dumpsys connectivity | grep -m1 'Active default network'").strip(), "crashes", [it[-150:] for it in shell("logcat -d -b crash | grep -E 'FATAL|Process:'").splitlines()][:12])
    do("pin", n=0); home(); panel("tiles after the restart"); tell("shown again", do("hide", SETTINGS, 0)); time.sleep(3); shell("am start -a android.settings.SETTINGS"); time.sleep(3); tell("settings back", top())


tell("END"); end()
