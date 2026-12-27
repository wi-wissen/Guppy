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
    step = max(1, picture.width // 640)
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


adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180); time.sleep(5)
shell("svc power stayon true; wm dismiss-keyguard; settings put system screen_off_timeout 1800000")
for apk in (rec_apps.owner(), apps.guest(GUEST), apps.guest(OTHER)):
    said = adb("install", "-r", apk); print("INSTALL", said.strip()[-300:], flush=True)
    if "Success" not in said: raise SystemExit("not installed")
print("OWNER", shell(f"dpm set-device-owner '{OWNER}/{OWNER}.Main$Admin' 2>&1").strip()[:200], flush=True)
do("home"); shell("input keyevent KEYCODE_HOME"); time.sleep(3)
OPS = "android:system_alert_window,android:project_media"
guest = lambda go="": (shell(f"am start -f 0x10008000 -n {GUEST}/{GUEST}.Main {go}"), time.sleep(3))


def helpers(): tell("accessibility services:", shell("settings get secure enabled_accessibility_services").strip(), "| listeners:", shell("settings get secure enabled_notification_listeners").strip()[:120])


def in_picture():
    picture = Picture(); r, g, b = picture.at(picture.width // 2 - 150, 300)
    return "pill on the screen" if r > 220 and g < 60 and b > 220 else "NO pill on the screen"


def started(name):
    shell("logcat -c"); do("later", n=3); time.sleep(3.3); fronts = [top() for _ in range(5)]; time.sleep(4)
    tell(name, do("state"), "| in front", top(), "| meanwhile", list(dict.fromkeys(fronts)), in_picture())


@step("rights")
def rights():
    helpers(); tell("before", do("own", "android:project_media", 3)); tell("taken by the owner", do("own", OPS, 0)); tell("pill", do("pill", n=1))


@step("recording in lock task, the app of a pupil in front")
def recording():
    for name, features, packages in (("", FULL, [OWNER, GUEST]), ("strict, system ui not on the list", FULL | BLOCK, [OWNER, GUEST]), ("strict, system ui on the list", FULL | BLOCK, [OWNER, GUEST, "com.android.systemui"])):
        do("pin", n=0); home(); do("packages", ",".join(packages)); do("features", n=features); do("pin", n=1); home(); until(lambda: do("mode") == "1", 10)
        guest(); tell("lock task", do("mode"), name); started("first look"); look(f"looked at {features} {len(packages)}")
        home(); time.sleep(2); tell("on the start page", do("state"), in_picture()); guest(); tell("back in the app", do("state"))
        do("stop"); time.sleep(2); started("looked at again"); do("stop"); time.sleep(2)


@step("where the pill could be missing")
def missing():
    do("packages", f"{OWNER},{GUEST}"); do("features", n=FULL); guest(); started("start")
    def then(name):
        before = do("state"); time.sleep(3); tell(name, "| before", before.split(", ")[2:5], "| now", do("state").split(", ")[2:5], "|", in_picture(), "|", top())
    shell("cmd statusbar expand-notifications"); time.sleep(2); then("shade open"); tell("in the shade", words(40)); look("shade while looked at"); shell("cmd statusbar collapse")
    shell(f"pm revoke {GUEST} android.permission.CAMERA; pm clear-permission-flags {GUEST} android.permission.CAMERA user-set user-fixed"); guest("--es go permission"); then("permission question"); look("question while looked at"); shell("input keyevent KEYCODE_BACK")
    guest("--es go files"); then("file picker"); shell("input keyevent KEYCODE_BACK")
    guest("--es go share"); then("share sheet"); shell("input keyevent KEYCODE_BACK")
    guest("--es go details"); then("settings page in the task of the app"); look("settings while looked at"); shell("input keyevent KEYCODE_BACK")
    shell("input keyevent --longpress KEYCODE_POWER"); time.sleep(2); then("power menu"); shell("input keyevent KEYCODE_BACK")
    guest(); shell("input keyevent KEYCODE_SLEEP"); time.sleep(5); shell("input keyevent KEYCODE_WAKEUP"); time.sleep(3); then("screen off and on, before unlocking"); shell("wm dismiss-keyguard"); time.sleep(2); then("unlocked")
    guest(); then("at work again")


installed = shell("pm list packages").replace("package:", "").split()
HELPERS = [it for it in installed if re.search(r"documentsui|permissioncontroller|intentresolver|printspooler|\.camera2?$|GoogleCamera|providers\.media\.module|photopicker", it)]


def opens(what, task=False):
    """What stands in front when the app of a pupil asks for something."""
    shell(f"am force-stop {GUEST}"); home(); shell("logcat -c")
    shell(f"am start -f 0x10008000 -n {GUEST}/{GUEST}.Main --es go {what} --ez task {str(task).lower()}"); time.sleep(4)
    said = [it.split("Guest")[-1].strip(" :()0123456789") for it in shell("logcat -d -s Guest:I").splitlines() if "Guest" in it][-1:]
    refused = "violation" in shell("logcat -d | grep -i 'Lock Task Mode violation'")
    return f"{what}{' as a new task' if task else ''}: {top()}{' REFUSED by lock task' if refused else ''} {said}"


def pinned(features, packages):
    do("pin", n=0); home(); do("packages", ",".join(packages)); answer = do("features", n=features); do("pin", n=1); home()
    until(lambda: do("mode") == "1", 10)
    tell("lock task", do("mode"), "features", answer)


@step("the pill on a second display")
def second():
    do("pin", n=0); home(); shell("settings put global overlay_display_devices 1280x720/160"); time.sleep(6); tell(do("pill", n=1)); time.sleep(2); guest(); look("two displays app in front")
    where = lambda: re.findall(r"PILL\d|isOnScreen=\w+", shell("dumpsys window windows | grep -A40 'Window #.*PILL' | grep -E 'Window #|isOnScreen'"))
    tell("nothing in the way", where()); guest("--es go details"); tell("settings page", top(), where(), in_picture()); shell("am start -f 0x10008000 -a android.settings.SETTINGS"); time.sleep(3); tell("settings", top(), where(), in_picture())
    shell("settings delete global overlay_display_devices"); time.sleep(3); do("pill", n=1); home()


ASKS = ["permission", "files", "content", "photos", "camera", "share", "print", "install", "web", "details", "notes", "android.settings.WIFI_SETTINGS", "android.settings.SETTINGS",
        "android.settings.panel.action.INTERNET_CONNECTIVITY", "android.settings.BLUETOOTH_SETTINGS", "android.settings.ACCESSIBILITY_SETTINGS", "android.settings.INPUT_METHOD_SETTINGS", "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"]


@step("1 What an app asks for in lock task")
def asks():
    for name, features, packages in (("only the app on the list", FULL, [OWNER, GUEST]), ("strict, only the app on the list", FULL | BLOCK, [OWNER, GUEST]), ("strict, with the helpers of Android", FULL | BLOCK, [OWNER, GUEST, *HELPERS, "android"])):
        pinned(features, packages); print("  --", name, flush=True)
        for what in ASKS:
            if what == "camera": shell(f"pm grant {GUEST} android.permission.CAMERA")
            elif what == "permission": shell(f"pm revoke {GUEST} android.permission.CAMERA; pm clear-permission-flags {GUEST} android.permission.CAMERA user-set user-fixed")
            tell(opens(what))
        for what in ("android.settings.WIFI_SETTINGS", "android.settings.SETTINGS", "files", "camera", "web"): tell(opens(what, True))
        look(name.replace(",", ""))
        if BLOCK & features and len(packages) > 2: opens("share"); look("share sheet strict"); opens("files"); look("files strict")


@step("after a restart, nothing touched")
def restart():
    do("stop"); do("auto", n=1); do("pin", n=1); time.sleep(2); adb("reboot"); time.sleep(20); adb("wait-for-device")
    tell("booted", until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240))
    tell("start page by itself", until(lambda: "owner" in top(), 60), top())
    said = lambda: [it.split("Owner")[-1].strip(" :") for it in shell("logcat -d -s Owner:I").splitlines() if "Owner" in it]
    tell("pill by itself", until(lambda: any("pill after boot" in it for it in said()), 90), said(), in_picture()); tell("lock task", do("mode")); helpers()
    tell("rights", shell(f"appops get {OWNER} SYSTEM_ALERT_WINDOW; appops get {OWNER} PROJECT_MEDIA").split("\n")); guest(); tell("app in front", top())
    until(lambda: any("recording after boot" in it for it in said()), 90); time.sleep(6)
    tell("recording by itself", do("state"), "| in front", top(), in_picture(), said()); look("after the restart"); home(); guest(); tell("goes on", do("state"))


tell("END"); end()
