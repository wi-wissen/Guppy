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


def find(pattern): return next((n for n in parts() if re.search(pattern, (n.get("text") or "") + " " + (n.get("content-desc") or ""), re.I)), None)


def lock(on):
    do("pin", n=0); home()
    if on: do("packages", f"{OWNER},{GUEST}"); do("features", n=FULL); do("pin", n=1); home(); until(lambda: do("mode") == "1", 10)


@step("a. Locks as icons in the bar")
def icons():
    if API >= 33: shell(f"pm grant {OWNER} android.permission.POST_NOTIFICATIONS")
    lock(True)
    for how in ("own", "together"):
        for many in (3, 5, 8):
            do("locks", how, many); shell(f"am start -n {GUEST}/{GUEST}.Main"); time.sleep(3); strip(f"bar {how} {many}"); tell("groups Android made", sorted(set(re.findall(r"[Aa]utogroup\w*|Aggregate_\w+", shell("dumpsys notification --noredact")))))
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


@step("b. The list of tiles")
def tiles():
    lock(False); do("locks", n=0); panel("tiles before"); tell("without the right", do("tiles", OURS)); shell(f"pm grant {OWNER} android.permission.WRITE_SECURE_SETTINGS")
    tell("with the right", do("tiles", OURS)); time.sleep(3); panel("tiles of ours")
    node = find("Internet of the class")
    if node is not None: shell("input tap %d %d" % middle(node)); time.sleep(2); tell("own tile", "tile clicked" in shell("logcat -d -s Owner:I"))
    panel("before editing"); node = find("edit")
    if node is not None:
        shell("input tap %d %d" % middle(node)); time.sleep(3); tell("edit page", words(60)); look("edit page")
        more = [n for n in parts() if re.search("airplane|battery|cast|hotspot|data saver|night", (n.get("text") or "") + (n.get("content-desc") or ""), re.I)]; mine = find("dark|flashlight|rotat")
        if more and mine is not None:
            x, y = middle(more[0]); u, w = middle(mine); shell(f"input tap {x} {y}"); time.sleep(1); shell(f"input draganddrop {x} {y} {u} {w} 2500"); time.sleep(2)
        tell("after a try to add", (more[0].get("text") or more[0].get("content-desc")) if more else None, kept())
        shell("input keyevent KEYCODE_BACK"); time.sleep(1); shell("input keyevent KEYCODE_BACK")
    panel("after the edit"); tell("written again", do("tiles", OURS)); time.sleep(3); panel("tiles written again")
    lock(True); panel("tiles in lock task"); lock(False)


@step("2. Android's settings hidden, the bar open")
def hidden():
    tell(do("hide", SETTINGS, 1)); time.sleep(5); home(); tell("settings opened", shell("am start -a android.settings.SETTINGS 2>&1").strip()[-160:], top())
    panel("bar with hidden settings")
    for pattern, hold in (("rotat", True), ("dark", True), ("flashlight", True), ("^ ?(open )?settings|settings$", False), ("edit", True)):
        shell("cmd statusbar expand-settings"); time.sleep(2); node = find(pattern)
        if node is None: tell(pattern, "not there"); continue
        x, y = middle(node); shell(f"input swipe {x} {y} {x} {y} {1200 if hold else 40}"); time.sleep(3); tell(pattern, "held" if hold else "tapped", "->", top()); shell("input keyevent KEYCODE_BACK"); home()
    do("tiles", "internet,wifi,bt,dnd,airplane,rotation,cast"); time.sleep(3)
    for pattern in ("internet|wi-fi", "bluetooth", "airplane", "modes|disturb"):
        for hold in (False, True):
            shell("cmd statusbar expand-settings"); time.sleep(2); node = find(pattern)
            if node is None: tell(pattern, "not there"); continue
            x, y = middle(node); shell(f"input swipe {x} {y} {x} {y} {1200 if hold else 40}"); time.sleep(3); tell(pattern, "held" if hold else "tapped", "->", top(), words(12)); shell("input keyevent KEYCODE_BACK"); home()
    guest("--es go permission"); tell("a permission question", top()); shell("input keyevent KEYCODE_BACK"); guest("--es go files"); tell("file picker", top()); shell("input keyevent KEYCODE_BACK")
    tell("crashes", [it[-150:] for it in shell("logcat -d -b crash | grep -E 'FATAL|Process:|Exception'").splitlines()][:12]); tell("shown again", do("hide", SETTINGS, 0))


@step("b. After a restart")
def restart():
    do("tiles", OURS); do("locks", "own", 3); time.sleep(3); adb("reboot"); time.sleep(20); adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240); time.sleep(25)
    panel("tiles after a restart"); tell("locks after a restart, nobody posted them again", left())


tell("END"); end()
