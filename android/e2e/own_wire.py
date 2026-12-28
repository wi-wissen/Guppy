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
DARK = "android.settings.DARK_THEME_SETTINGS"
def pushes():
    """The pages that were pushed away: what, after how many ms noticed, after how many ms our page was back."""
    said = do("pushes"); return [tuple(it.split(":")) for it in said.split(";") if it.count(":") == 2]


def sums(name, times, found):
    back = sorted(int(it[2]) for it in found); seen_ = sorted(int(it[1]) for it in found)
    tell(name, f"{len(found)} pushes at {times} tries", "| noticed after ms, middle", seen_[len(seen_) // 2] if seen_ else "-", "most", seen_[-1] if seen_ else "-", "| ours is back after ms, middle", back[len(back) // 2] if back else "-", "most", back[-1] if back else "-", "| pages", sorted({it[0] for it in found}))


front_now = lambda: next((re.findall(r"[\w.]+/[\w.$]+", it)[0] for it in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in it and "/" in it), "?")


@step("rights")
def rights():
    do("pin", n=0); [do("restrict", it, 1) for it in RULES]; home()
    tell("before", do("usage")); tell("given by the owner to itself", do("own", "android:get_usage_stats,android:system_alert_window", 0)); guest(); home(); tell("after", do("usage"))
    if API >= 33: shell(f"pm grant {GUEST} android.permission.POST_NOTIFICATIONS")


def link(what, times=20, wait=1.6):
    stayed = 0
    for _ in range(times):
        guest_front = shell(f"am start -f 0x10008000 -n {GUEST}/{GUEST}.Main --es go {what} >/dev/null"); time.sleep(wait)
        if re.search("settings|role.ui|safety", front_now(), re.I) and "Disabled" not in front_now(): stayed += 1; shell("input keyevent HOME"); time.sleep(.5)
    return stayed


@step("Links from an app")
def links():
    for every in (1,):
        do("guard", n=every); time.sleep(2)
        for what in ("details", "android.settings.SETTINGS", DARK, "android.settings.WIFI_SETTINGS", "android.settings.HOME_SETTINGS", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", "android.settings.PRIVACY_SETTINGS"):
            pushes(); stayed = link(what, 20); sums(f"by the hidden window, {what}", 20, pushes()); tell("   stayed in front", stayed)


@step("A fast finger")
def finger():
    do("guard", n=0); shell(f"am start -a {DARK}"); time.sleep(3); look("dark page"); nodes_ = [n for n in parts() if n.get("checkable") == "true" or "Switch" in n.get("class", "")]; tell("switches", len(nodes_), words(12))
    if not nodes_: return
    x, y = middle(nodes_[0]); state = lambda: shell("cmd uimode night").strip(); a = state(); shell(f"input tap {x} {y}"); time.sleep(2); b = state(); tell("a slow finger, nobody watches", a, "->", b)
    if a != b: shell(f"input tap {x} {y}"); time.sleep(2)
    home()
    for every in (1,):
        do("guard", n=every); changed = 0
        for _ in range(20):
            before = state(); shell(f"am start -a {DARK} >/dev/null; for i in 1 2 3 4 5 6; do input tap {x} {y} & sleep 0.08; done; wait"); time.sleep(1.5); after = state(); changed += before != after
            if before != after: shell("cmd uimode night " + ("yes" if "yes" in before else "no"))
        sums(f"by the hidden window, six taps from the first moment", 20, pushes()); tell("   something changed in", changed, "of 20")


@step("Tiles held, gear, Manage")
def bar():
    do("guard", n=1); time.sleep(2); tell("listens", "wire listens" in shell("logcat -d -s Owner:I"), [it[-90:] for it in shell("logcat -d -s Owner:I | grep -E 'wire|guard ERROR'").splitlines()][-3:]); shell("cmd statusbar expand-settings"); time.sleep(3); all_ = parts(); look("panel")
    clicks = [(n, ((n.get("content-desc") or n.get("text") or "") + " " + (n.get("resource-id") or "").split("/")[-1]).replace("\n", " ").strip()[:50]) for n in all_ if n.get("package") == "com.android.systemui" and n.get("clickable") == "true"]; tell("in the panel", [t for _, t in clicks])
    spots = [(t, middle(n), True) for n, t in clicks if re.match(r"internet|bluetooth|modes|do not|airplane|auto-rotate", t, re.I)] + [(t, middle(n), False) for n, t in clicks if re.search(r"settings_button|^settings|open settings", t, re.I) and "edit" not in t.lower()]
    shell("cmd statusbar collapse")
    for name, (x, y), hold in spots:
        pushes(); stayed = 0
        for _ in range(20):
            shell("cmd statusbar expand-settings"); time.sleep(1.1); shell(f"input swipe {x} {y} {x} {y} {900 if hold else 40}"); time.sleep(1.7); stayed += "settings/" in front_now() and "Disabled" not in front_now(); shell("cmd statusbar collapse"); shell("input keyevent HOME")
        sums(("held " if hold else "tapped ") + name, 20, pushes()); tell("   stayed in front", stayed, "of 20")
    shell(f"am broadcast -n '{GUEST}/{GUEST}.Main$Post' --es text hi --ei id 3"); time.sleep(5); shell("cmd statusbar expand-notifications"); time.sleep(2); node = find("^manage|^settings$|notification settings"); shell("cmd statusbar collapse")
    if node is not None:
        x, y = middle(node); pushes(); stayed = 0
        for _ in range(20): shell("cmd statusbar expand-notifications"); time.sleep(1.1); shell(f"input tap {x} {y}"); time.sleep(1.7); stayed += "settings/" in front_now(); shell("cmd statusbar collapse"); shell("input keyevent HOME")
        sums("Manage", 20, pushes()); tell("   stayed in front", stayed, "of 20")
    # out of the recent apps
    shell("am start -a android.settings.SETTINGS"); time.sleep(2); shell("input keyevent APP_SWITCH"); time.sleep(2); tell("recent apps", front_now(), words(12)); look("recents"); shell("input tap 1280 700"); time.sleep(2); tell("tapped there", front_now(), pushes()); home()


@step("What must stay")
def stays():
    do("guard", n=1); pushes()
    for what in ("permission", "files", "share", "photos"):
        if what == "permission": shell(f"pm revoke {GUEST} android.permission.CAMERA; pm clear-permission-flags {GUEST} android.permission.CAMERA user-set user-fixed")
        opens(what); time.sleep(4); tell(what, front_now())
    tell("pushed meanwhile", pushes()); do("guard", n=0); shell("am start -a android.settings.CAST_SETTINGS"); time.sleep(4); tell("projector page while nobody watches", front_now()); do("guard", n=1); time.sleep(2); tell("watching begins while it is open", front_now()); home()


@step("What it costs")
def cost():
    hz = 100; pid = shell("pidof system_server").strip(); ticks = lambda: sum(map(int, shell(f"cat /proc/{pid}/stat").rsplit(")", 1)[1].split()[11:13])) * 1000 // hz
    for every in (0, 1):
        do("guard", n=every); guest(); time.sleep(5); a, s = do("cost").split(","), ticks(); time.sleep(60); b, t = do("cost").split(","), ticks()
        tell(f"by the hidden window", "processor time of ours in 60 s:", int(b[0]) - int(a[0]), "ms, of system_server:", t - s, "ms, rounds", int(b[1]) - int(a[1]))
    do("guard", n=1); shell("input keyevent SLEEP"); time.sleep(5); a = do("cost").split(","); time.sleep(60); b = do("cost").split(","); tell("screen off, rounds in 60 s", int(b[1]) - int(a[1])); shell("dumpsys deviceidle force-idle"); time.sleep(60); c = do("cost").split(","); tell("forced sleep, rounds in 60 s", int(c[1]) - int(b[1]))
    shell("dumpsys deviceidle unforce; input keyevent WAKEUP; wm dismiss-keyguard"); time.sleep(1); pushes(); stayed = link(DARK, 5); sums("right after waking", 5, pushes()); tell("   stayed", stayed)


@step("After a restart")
def restart():
    do("auto", n=1); do("guard", n=1); adb("reboot"); time.sleep(15); adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 240); time.sleep(20)
    tell("by itself", "guard after boot" in shell("logcat -d -s Owner:I"), do("usage")); pushes(); stayed = link(DARK, 20); sums("after the restart", 20, pushes()); tell("   stayed", stayed)


tell("END"); end()
