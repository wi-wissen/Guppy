#!/usr/bin/env python3
"""Trial: what a device owner can do alone, without an accessibility service and without a notification listener."""
import base64, os, re, struct, time, traceback, xml.etree.ElementTree, zlib
import apps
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


def opens(what, task=False):
    """What stands in front when the app of a pupil asks for something."""
    shell(f"am force-stop {GUEST}"); home(); shell("logcat -c")
    shell(f"am start -n {GUEST}/{GUEST}.Main --es go {what} --ez task {str(task).lower()}"); time.sleep(4)
    said = [it.split("Guest")[-1].strip(" :()0123456789") for it in shell("logcat -d -s Guest:I").splitlines() if "Guest" in it][-1:]
    refused = "violation" in shell("logcat -d | grep -i 'Lock Task Mode violation'")
    return f"{what}{' as a new task' if task else ''}: {top()}{' REFUSED by lock task' if refused else ''} {said}"


adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180); time.sleep(5)
shell("settings put secure stylus_handwriting_enabled 0; svc power stayon true; wm dismiss-keyguard")
for apk in (apps.owner(), apps.guest(GUEST), apps.guest(OTHER)):
    print("INSTALL", "Success" in adb("install", "-r", apk), flush=True)
print("OWNER", shell(f"dpm set-device-owner '{OWNER}/{OWNER}.Main$Admin' 2>&1").strip()[:200], flush=True)
do("home"); shell("input keyevent KEYCODE_HOME"); time.sleep(3)
installed = shell("pm list packages").replace("package:", "").split()
HELPERS = [it for it in installed if re.search(r"documentsui|permissioncontroller|intentresolver|printspooler|\.camera2?$|GoogleCamera|providers\.media\.module|photopicker", it)]
tell("services that help", shell("settings get secure enabled_accessibility_services").strip(), "| listeners", shell("settings get secure enabled_notification_listeners").strip()[:200])
tell("helpers", HELPERS)
for package in (GUEST, OTHER):
    if API >= 33: shell(f"pm grant {package} android.permission.POST_NOTIFICATIONS")


def pinned(features, packages):
    do("pin", n=0); home(); do("packages", ",".join(packages)); answer = do("features", n=features); do("pin", n=1); home()
    until(lambda: do("mode") == "1", 10)
    tell("lock task", do("mode"), "features", answer)


def post(package, id, text): shell(f"am broadcast -n '{package}/{GUEST}.Main$Post' --es text '{text}' --ei id {id}")


@step("1 The bar in lock task")
def bar():
    for features in (FULL, FULL | GUARD):
        pinned(features, [OWNER, GUEST])
        post(GUEST, 1, "hello"); post(OTHER, 2, "stranger"); time.sleep(1); look(f"heads-up {features}")
        shell(f"am start -n {GUEST}/{GUEST}.Main"); time.sleep(6)
        shell("input swipe 600 2 600 1100 350"); time.sleep(2); tell("swipe on the left", top(), words()); look(f"swipe left {features}")
        shell("cmd statusbar collapse"); time.sleep(1); shell("input swipe 2200 2 2200 1100 350"); time.sleep(2); tell("swipe on the right", top(), words(40)); look(f"swipe right {features}")
        shell("input swipe 1300 300 1300 1300 350"); time.sleep(2); tell("pulled down once more", words(40))
        shell("cmd statusbar collapse"); time.sleep(1); shell("cmd statusbar expand-settings"); time.sleep(2); tell("quick settings asked for", words(40)); look(f"quick settings {features}")


@step("1 A notification in lock task")
def tapped():
    for package in (GUEST, OTHER):
        home(); post(package, 5, "tap me"); time.sleep(6); shell("cmd statusbar expand-notifications"); time.sleep(2)
        node = next((n for n in parts() if f"Note of {package}" in (n.get("text") or "")), None)
        if node is None: tell(package, "not in the shade", words(30)); continue
        x, y = middle(node); shell(f"input swipe {x} {y} {x} {y} 1200"); time.sleep(2); held = words(40); tell(package, "held", held); look(f"held {package.split('.')[-1]}")
        gear = next((n for n in parts() if re.search("settings", (n.get("text") or "") + (n.get("content-desc") or ""), re.I)), None)
        if gear is not None: shell("input tap %d %d" % middle(gear)); time.sleep(3); tell("its way to the settings", top())
        home(); shell("cmd statusbar expand-notifications"); time.sleep(2)
        node = next((n for n in parts() if f"Note of {package}" in (n.get("text") or "")), None)
        if node is not None: shell("input tap %d %d" % middle(node)); time.sleep(3); tell(package, "tapped", top())


@step("1 Recents and split screen in lock task")
def recents():
    shell(f"am start -n {GUEST}/{GUEST}.Main"); time.sleep(3); shell("input keyevent KEYCODE_APP_SWITCH"); time.sleep(3)
    tell("recents", top(), words(30)); look("recents")
    home(); tell("home from there", top())
    shell(f"am start -n {GUEST}/{GUEST}.Main --windowingMode 6"); time.sleep(3); tell("split screen asked for", top(), shell("dumpsys activity activities | grep -m3 -i 'mWindowingMode=multi\\|split'").strip()[:200])
    shell("input keyevent --longpress KEYCODE_POWER"); time.sleep(3); tell("power button held", top(), words(20)); shell("input keyevent KEYCODE_BACK")


ASKS = ["permission", "files", "content", "photos", "camera", "share", "print", "install", "web", "details", "notes", "android.settings.WIFI_SETTINGS", "android.settings.SETTINGS",
        "android.settings.panel.action.INTERNET_CONNECTIVITY", "android.settings.BLUETOOTH_SETTINGS", "android.settings.ACCESSIBILITY_SETTINGS", "android.settings.INPUT_METHOD_SETTINGS", "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"]


@step("1 What an app asks for in lock task")
def asks():
    for name, features, packages in (("only the app on the list", FULL, [OWNER, GUEST]), ("strict, only the app on the list", FULL | BLOCK, [OWNER, GUEST]), ("strict, with the helpers of Android", FULL | BLOCK, [OWNER, GUEST, *HELPERS])):
        pinned(features, packages); print("  --", name, flush=True)
        for what in ASKS:
            if what == "camera": shell(f"pm grant {GUEST} android.permission.CAMERA")
            elif what == "permission": shell(f"pm revoke {GUEST} android.permission.CAMERA; pm clear-permission-flags {GUEST} android.permission.CAMERA user-set user-fixed")
            tell(opens(what))
        for what in ("android.settings.WIFI_SETTINGS", "android.settings.SETTINGS", "files", "camera", "web"): tell(opens(what, True))
        look(name.replace(",", ""))
        if BLOCK & features and len(packages) > 2: opens("share"); look("share sheet strict"); opens("files"); look("files strict")


@step("4 The pill without an accessibility service")
def pill():
    tell("right to draw", do("op", f"android:system_alert_window,{OWNER}", 0)); tell("pill", do("pill", n=1)); time.sleep(1)
    def seen():
        picture = Picture(); there = any(abs(r - 255) + g + abs(b - 255) < 60 for r, g, b in (picture.at(picture.width // 2 - 150 + d, 215) for d in range(0, 300, 20)))
        state = " ".join(re.findall(r"PILL\d", shell("dumpsys window windows | grep -E 'Window #.*PILL'"))), re.findall(r"isOnScreen=\w+|isVisible=\w+", shell("dumpsys window windows | grep -A40 'Window #.*PILL' | grep -E 'isOnScreen|isVisible'"))
        return ("in the picture" if there else "NOT in the picture"), state
    pinned(FULL, [OWNER, GUEST, *HELPERS]); tell("on the start page", seen())
    shell(f"am start -n {GUEST}/{GUEST}.Main"); time.sleep(3); tell("over an app in lock task", seen()); look("pill over app")
    shell("cmd statusbar expand-notifications"); time.sleep(2); tell("with the shade open", seen()); look("pill and shade"); shell("cmd statusbar collapse")
    shell("input keyevent KEYCODE_APP_SWITCH"); time.sleep(3); tell("in recents", seen())
    shell(f"pm revoke {GUEST} android.permission.CAMERA; pm clear-permission-flags {GUEST} android.permission.CAMERA user-set user-fixed"); opens("permission"); tell("over a permission question", top(), seen()); look("pill and permission")
    for what in ("files", "share", "camera"): opens(what); tell("over", what, seen())
    shell("settings put global overlay_display_devices 1280x720/160"); time.sleep(5); tell("a second display", do("pill", n=1)); time.sleep(2)
    tell(seen(), shell("dumpsys window windows | grep -A3 'Window #.*PILL' | grep -oE 'mDisplayId=[0-9]+|PILL[0-9]+'").split()); look("pill two displays")
    do("pin", n=0); home(); shell("am start -a android.settings.SETTINGS"); time.sleep(3); tell("over Android's settings, no lock task", top(), seen())
    shell("settings delete global overlay_display_devices"); time.sleep(3); do("pill", n=0); home()


LIMITS = ("no_config_wifi,no_config_bluetooth,no_config_tethering,no_config_mobile_networks,no_config_vpn,disallow_config_private_dns,no_network_reset,no_airplane_mode,no_config_date_time,"
          "no_config_locale,no_config_credentials,no_control_apps,no_config_location,no_adjust_volume" + (",no_change_wifi_state" if API >= 33 else "") + (",disallow_config_default_apps" if API >= 34 else ""))


@step("2 The open bar with restrictions")
def open_bar():
    do("pin", n=0); home(); tell("mode", do("mode"), "restrictions", do("restrict", LIMITS, 1), "settings suspended:", do("suspend", SETTINGS, 1))
    def tiles():
        shell("cmd statusbar expand-settings"); time.sleep(2)
        return [n for n in parts() if n.get("package") == "com.android.systemui" and n.get("clickable") == "true" and (n.get("content-desc") or n.get("text"))]
    name = lambda n: (n.get("content-desc") or n.get("text")).replace("\n", " ")[:70]
    first = tiles(); tell("in the panel", [name(n) + (" [off]" if n.get("enabled") == "false" else "") for n in first], "| texts", words(60)); look("open quick settings")
    for held in (False, True):
        for node in first[:16]:
            home(); before = tiles(); x, y = middle(node); was = next((name(n) + "/" + n.get("checked", "") for n in before if n.get("bounds") == node.get("bounds")), "?")
            shell(f"input swipe {x} {y} {x} {y} {900 if held else 40}"); time.sleep(2.5); front = top(); now = next((name(n) + "/" + n.get("checked", "") for n in parts() if n.get("bounds") == node.get("bounds")), "gone")
            tell("HELD" if held else "TAPPED", was, "->", now, "| front", front)
            shell("input keyevent KEYCODE_BACK")
    tell("afterwards", {key: shell(f"settings get global {key}").strip() for key in ("airplane_mode_on", "wifi_on", "bluetooth_on", "zen_mode")})
    do("suspend", SETTINGS, 0); do("restrict", LIMITS, 0)


@step("3 Notifications without a listener")
def notes():
    who = lambda: sorted(set(re.findall(r"NotificationRecord\(.*?pkg=([\w.]+)", shell("dumpsys notification --noredact"))))
    for package in (GUEST, OTHER): post(package, 7, "before"); shell(f"am start-foreground-service -n '{package}/{GUEST}.Main$Work'")
    time.sleep(3); tell("before", who())
    if API < 33: tell("app-op", do("op", f"android:post_notification,{OTHER}", 1))
    else: tell("denied by the owner", do("deny", GUEST))
    time.sleep(2); tell("right after", who())
    shell(f"am force-stop {OTHER}; am force-stop {GUEST}"); time.sleep(1)
    for package in (GUEST, OTHER): post(package, 8, "after"); shell(f"am start-foreground-service -n '{package}/{GUEST}.Main$Work'")
    time.sleep(4); tell("posted again", who()); tell("work goes on", [p for p in (GUEST, OTHER) if "isForeground=true" in shell(f"dumpsys activity services {p}")])
    shell("cmd statusbar expand-notifications"); time.sleep(2); tell("in the shade", words(50)); look("shade after")


tell("END"); os.system("true"); end()
