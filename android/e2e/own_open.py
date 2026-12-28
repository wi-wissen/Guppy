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


RULES = ["no_config_wifi", "no_change_wifi_state", "no_airplane_mode", "no_config_bluetooth", "no_config_location", "no_config_tethering", "no_config_mobile_networks", "no_config_credentials", "no_config_vpn",
         "no_config_date_time", "no_config_locale", "no_control_apps", "no_add_user", "no_factory_reset", "no_safe_boot", "disallow_config_private_dns", "no_network_reset", "no_adjust_volume"]
KEYS = {"wifi_on": "global", "bluetooth_on": "global", "airplane_mode_on": "global", "zen_mode": "global", "mobile_data": "global", "low_power": "global", "location_mode": "secure", "accelerometer_rotation": "system", "night_display_activated": "secure", "accessibility_display_inversion_enabled": "secure", "ui_night_mode": "secure"}


def values():
    lines = shell("; ".join(f"settings get {where} {key}" for key, where in KEYS.items())).splitlines()
    return dict(zip(KEYS, (it.strip() for it in lines)))


def tiles_open(page=0):
    shell("cmd statusbar collapse"); time.sleep(.7); shell("cmd statusbar expand-settings"); time.sleep(2)
    for _ in range(page): swipe_page()
    return [n for n in parts() if n.get("package") == "com.android.systemui" and n.get("clickable") == "true" and (n.get("content-desc") or n.get("text"))]


def swipe_page():
    # In the middle of the tiles: Android 16 has them on the left half, the others over the whole width or in the middle.
    x = 700 if API >= 35 else 1500
    shell(f"input swipe {x + 350} 450 {x - 350} 450 150"); time.sleep(1.2)


label = lambda n: (n.get("content-desc") or n.get("text")).replace("\n", " ").strip()[:60]
plain = lambda n: re.split(r"[.,]", label(n))[0].strip().lower()


def every_tile(state):
    print("  --", state, flush=True); seen = {}
    for page in range(3):
        for node in tiles_open(page):
            if plain(node) and plain(node) not in seen and not re.search(r"^\d+:\d+|expand|collapse|manage|clear|silent|^edit|notification", plain(node)): seen[plain(node)] = (page, node.get("bounds"), label(node))
    tell("tiles", [f"{name} (page {page + 1})" for name, (page, *_ ) in seen.items()]); look(f"tiles {state}")
    for name, (page, bounds, _) in list(seen.items())[:26]:
        for hold in (False, True):
            node = next((n for n in tiles_open(page) if plain(n) == name), None)
            if node is None: tell(name, "not found again"); break
            before = values(); x, y = middle(node); shell(f"input swipe {x} {y} {x} {y} {1100 if hold else 40}"); time.sleep(2.5)
            front, after = top(), values(); changed = {key: f"{before[key]}->{after[key]}" for key in KEYS if before.get(key) != after.get(key)}
            dialog = "" if "NotificationShade" in front or "/" in front.split("focus")[-1] else words(14)
            tell("HELD  " if hold else "TAPPED", f"{name!r}", "changed", changed or "nothing", "| front", front, dialog)
            shell("input keyevent KEYCODE_BACK")
            for key, where in KEYS.items():
                if key in changed and key in ("accelerometer_rotation", "accessibility_display_inversion_enabled", "low_power", "zen_mode"): shell(f"settings put {where} {key} {before[key]}")
            if "airplane_mode_on" in changed: shell("cmd connectivity airplane-mode disable")
            if "wifi_on" in changed: time.sleep(1); tell("  Wi-Fi back by the owner:", do("wifi", n=1), "wifi_on", (time.sleep(3), values()["wifi_on"])[1])
            if "bluetooth_on" in changed: time.sleep(1); tell("  Bluetooth back by the owner:", do("blue", n=1), "bluetooth_on", (time.sleep(4), values()["bluetooth_on"])[1])
    home()


WAYS = ["details", "notes", "android.settings.SETTINGS", "android.settings.WIFI_SETTINGS", "android.settings.BLUETOOTH_SETTINGS", "android.settings.panel.action.INTERNET_CONNECTIVITY", "android.settings.panel.action.VOLUME",
        "android.settings.ACCESSIBILITY_SETTINGS", "android.settings.INPUT_METHOD_SETTINGS", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", "android.settings.CAST_SETTINGS", "android.settings.HOME_SETTINGS", "permission", "files", "share", "photos"]


def ways(state):
    for what in WAYS: tell(state, opens(what))
    for name, taps in (("Manage in the shade", ["^manage"]), ("gear of a held notification", ["=Note of", "settings"])):
        guest(); shell(f"am broadcast -n '{GUEST}/{GUEST}.Main$Post' --es text hi --ei id 3"); time.sleep(5); shell("cmd statusbar expand-notifications"); time.sleep(2); did = []
        for it in taps:
            node = find(it.lstrip("=")); did.append(node is not None)
            if node is not None: x, y = middle(node); shell(f"input swipe {x} {y} {x} {y} {1200 if it.startswith('=') else 40}"); time.sleep(2.5)
        tell(state, name, did, "->", top()); shell("cmd statusbar collapse")


@step("Android with the restrictions, no lock task")
def rules():
    if API >= 31: shell(f"pm grant {OWNER} android.permission.BLUETOOTH_CONNECT")
    if API >= 33: shell(f"pm grant {GUEST} android.permission.POST_NOTIFICATIONS")
    do("pin", n=0); home(); tell("restrictions", [(it, said) for it in RULES if (said := do("restrict", it, 1).strip()) != "refused:"] or "all taken")
    shell("settings put secure location_mode 3; svc wifi enable; svc bluetooth enable")
    tell("suspending the settings, not possible:", do("suspend", SETTINGS, 1))


@step("Settings suspended where Android allows it")
def suspended(): every_tile("suspended"); ways("suspended")


@step("The list of tiles, written")
def written():
    shell(f"pm grant {OWNER} android.permission.WRITE_SECURE_SETTINGS"); tell("before", kept()); tell("asked", do("tiles", OURS)); time.sleep(4); tell("after", kept()); panel("tiles written")
    tell("by command", shell(f"cmd statusbar set-tiles '{OURS}' 2>&1").strip()[:120], kept())


@step("Settings hidden")
def hidden():
    tell("suspended no more", do("suspend", SETTINGS, 0))
    if API == 30: tell("not on 11: it does not start afterwards"); return
    tell(do("hide", SETTINGS, 1)); time.sleep(4); every_tile("hidden"); ways("hidden")
    tell("shown for a moment", do("hide", SETTINGS, 0)); shell("am start -a android.settings.CAST_SETTINGS"); time.sleep(3); tell("projector page", top()); tell("hidden while it is open", do("hide", SETTINGS, 1)); time.sleep(2); tell("then", top())
    tell("crashes", [it[-140:] for it in shell("logcat -d -b crash | grep -E 'FATAL|Process:|Exception'").splitlines()][:12])


@step("A restart with hidden settings")
def restart():
    if API == 30: return
    tell("hidden", do("hide", SETTINGS, 1)); do("auto", n=1); began = time.time(); adb("reboot"); time.sleep(15); adb("wait-for-device")
    up = until(lambda: shell("getprop sys.boot_completed").strip() == "1", 300); tell("booted", up, round(time.time() - began), "s")
    if not up:
        print(shell("logcat -d -b all | grep -iE 'FallbackHome|HomeActivity|startHome|com.android.settings|SetupWizard|boot_progress' | tail -60")[:9000], flush=True); tell("user", shell("dumpsys user | grep -iE 'State:|unlock' | head -5")); look("does not start"); return
    time.sleep(30); tell("in front", top(), "hidden again", do("hide", SETTINGS, 1)); guest(); tell("app", top()); tell("network", shell("dumpsys connectivity | grep -m1 'Active default network'").strip()); look("started with hidden settings")
    tell("crashes", [it[-140:] for it in shell("logcat -d -b crash | grep -E 'FATAL|Process:|Exception'").splitlines()][:12])
    adb("reboot"); time.sleep(15); adb("wait-for-device"); tell("booted a second time", until(lambda: shell("getprop sys.boot_completed").strip() == "1", 300))


tell("END"); end()
