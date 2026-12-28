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
for apk in (rec_apps.owner(early=True), apps.guest(GUEST), apps.guest(OTHER)):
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


OURS = "rotation,dark,flashlight,custom(org.example.owner/.Main$Tile)"
kept = lambda: shell("settings get secure sysui_qs_tiles").strip()


def panel(name):
    shell("cmd statusbar collapse"); time.sleep(1); shell("cmd statusbar expand-settings"); time.sleep(3)
    tell(name, "| setting", kept(), "| panel", [(n.get("content-desc") or n.get("text")).replace("\n", " ")[:50] for n in parts() if n.get("clickable") == "true" and (n.get("content-desc") or n.get("text"))]); look(name)



installed = shell("pm list packages").replace("package:", "").split()
HELPERS = [it for it in installed if re.search(r"documentsui|permissioncontroller|intentresolver|printspooler|\.camera2?$|GoogleCamera|providers\.media\.module|photopicker", it)]


def opens(what, task=False):
    """What stands in front when the app of a pupil asks for something."""
    shell(f"am force-stop {GUEST}"); home(); shell("logcat -c")
    shell(f"am start -f 0x10008000 -n {GUEST}/{GUEST}.Main --es go {what} --ez task {str(task).lower()}"); time.sleep(4)
    said = [it.split("Guest")[-1].strip(" :()0123456789") for it in shell("logcat -d -s Guest:I").splitlines() if "Guest" in it][-1:]
    refused = "violation" in shell("logcat -d | grep -i 'Lock Task Mode violation'")
    return f"{what}{' as a new task' if task else ''}: {top()}{' REFUSED by lock task' if refused else ''} {said}"


up = lambda seconds: until(lambda: shell("getprop sys.boot_completed").strip() == "1", seconds)


def after(name):
    began = time.time(); time.sleep(12); adb("wait-for-device"); good = up(180); tell(name, "booted", good, round(time.time() - began), "s")
    if good:
        time.sleep(25); tell("in front", top(), "| lock task", do("mode"), "| early page seen", "early page" in shell("logcat -d -s Owner:I")); guest(); tell("app", top(), "| settings:", shell("am start -a android.settings.SETTINGS 2>&1").strip()[-90:])
        tell("crashes", [it[-140:] for it in shell("logcat -d -b crash | grep -E 'FATAL|Process:|Exception'").splitlines()][:9])
    else:
        look(name.replace(",", "")); tell("user", shell("dumpsys user | grep -iE 'State:' | head -3").strip(), "| home before unlocking", shell("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | grep /").split())
    return good


@step("Settings hidden, with a start page of its own before the unlocking")
def early():
    adb("root"); time.sleep(3); adb("wait-for-device"); do("auto", n=1); do("packages", f"{OWNER},{GUEST}")
    tell(do("hide", SETTINGS, 1)); time.sleep(3); adb("reboot")
    if not after("restart"):
        tell("rescue over USB", shell("pm unhide com.android.settings 2>&1").strip()[:200], "booted", up(60)); adb("reboot"); after("restart after the rescue"); return
    adb("root"); time.sleep(3); adb("wait-for-device"); tell("still hidden", do("hide", SETTINGS, 1)); shell("sync; sleep 1; (sleep 1; echo b > /proc/sysrq-trigger) >/dev/null 2>&1 &"); after("hard reset, as when the battery dies")
    adb("reboot"); after("once more")


tell("END"); end()
