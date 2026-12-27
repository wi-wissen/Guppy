#!/usr/bin/env python3
"""Taps what a person would have to tap, counts it, and writes down what Android does. It reports, it does not judge."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as E

APP, OUT, API = "trial.ownadb", os.environ.get("OUT", "out"), os.environ.get("API", "?")
os.makedirs(OUT, exist_ok=True)
log = open(f"{OUT}/result.txt", "w")
taps = 0


def say(*words):
    line = " ".join(str(w) for w in words)
    print(line, flush=True)
    log.write(line + "\n"); log.flush()


def run(*args, wait=40):
    try:
        done = subprocess.run(args, capture_output=True, text=True, timeout=wait)
        return (done.stdout + done.stderr).replace("\r", "").strip()
    except subprocess.TimeoutExpired:
        return "(no answer)"


def adb(*args, wait=40): return run("adb", "-s", MAIN, *args, wait=wait)
def sh(text, wait=40): return adb("shell", text, wait=wait)


def do(what, **extras):
    more = "".join(f" --ei {k} {v}" if isinstance(v, int) else f" --es {k} {v}" for k, v in extras.items())
    answer = sh(f"am broadcast --receiver-foreground -n {APP}/trial.Commands --es do {what}{more}")
    found = re.search(r'data="(.*)"', answer, re.S)
    return found.group(1) if found else answer


def nodes():
    for _ in range(3):  # never read an old one: a dump fails while the screen moves
        sh("rm -f /sdcard/ui.xml")
        if "dumped" in sh("uiautomator dump /sdcard/ui.xml"): break
    text = sh("cat /sdcard/ui.xml")
    try: return [n.attrib for n in E.fromstring(text[text.index("<?xml"):]).iter("node")]
    except (ValueError, E.ParseError): return []


def texts(): return [n["text"] or n["content-desc"] for n in nodes() if n["text"] or n["content-desc"]]
def shot(name): subprocess.run(f"adb -s {MAIN} exec-out screencap -p > {OUT}/{name}.png", shell=True, timeout=40)


def find(pattern, tries=4):
    for _ in range(tries):
        for n in nodes():
            if re.fullmatch(pattern, n["text"] or n["content-desc"], re.I):
                a, b, c, d = map(int, re.findall(r"\d+", n["bounds"]))
                return (a + c) // 2, (b + d) // 2
        time.sleep(1)


def settings(action, expected, more=""):
    """Opens a page of the settings. Right after a start an emulator needs more than one try."""
    for _ in range(5):
        sh(f"am start -a {action} {more}")
        time.sleep(4)
        if find(expected, 1): return True
    say(f"  {action} does not show {expected!r} but", texts()[:12], sh("dumpsys activity activities | grep -m2 -i resumedactivity"))
    return False


def tap(pattern, times=1, scroll=0):
    global taps
    at = find(pattern, 2 if scroll else 4)
    while not at and scroll:
        sh("input swipe 1700 1200 1700 500 400"); time.sleep(1); scroll -= 1
        at = find(pattern, 1)
    if not at:
        say(f"  NOT FOUND {pattern!r}; on the screen:", texts()[:40]); shot(f"missing-{taps}")
        return False
    for _ in range(times): sh(f"input tap {at[0]} {at[1]}"); taps += 1
    time.sleep(1.5)
    return True


MAIN = re.search(r"emulator-\d+", run("adb", "devices")).group()
say(f"== API {API}:", sh("getprop ro.build.fingerprint"), "secure", sh("getprop ro.adb.secure"))
say("install", adb("install", "-r", sys.argv[1], wait=120).splitlines()[-1])
for _ in range(20):
    owner = sh(f"dpm set-device-owner {APP}/trial.Admin")
    if "Success" in owner: break
    time.sleep(2)
say("owner", owner.splitlines()[0])
sh("settings put global development_settings_enabled 0")  # an emulator begins with 1, a tablet with 0
say("wifi", sh("cmd wifi status").splitlines()[:3])

if os.environ.get("ONLY") == "serial":
    say("\n== The serial number")
    number = sh("getprop ro.serialno")
    for step in ("look", "grant", "look", "default", "look", "grant", "deny", "look", "grant", "onkill", "look"):
        if step == "onkill" and int(API) < 33: continue
        say(f"{step:8}", do("serial", step=step, name=number)); time.sleep(3)
    say("alive   ", sh(f"pidof {APP}") or "no process")
    sh(f"am kill {APP}"); time.sleep(3)
    say("killed  ", do("serial", step="look", name=number))
    sys.exit()
say("\n== What a device owner can do alone")
say("begin          ", do("state"))
say("developer opts ", do("global", name="development_settings_enabled", value="1"))
say("secure settings", do("grant"))
sh("echo x > /sdcard/Download/before.txt")
say("not own file   ", do("files", name="before.txt"))
say("project media  ", do("appop", name="android:project_media"))
say("all files      ", do("appop", name="android:manage_external_storage"))
say("text size      ", do("font"))
say("write settings ", do("appop", name="android:write_settings"))
say("text size      ", do("font"), "| ADB sees", sh("settings get system font_scale"))
sh("settings put system font_scale 1.0")
say("seen from ADB  ", [l for l in sh(f"cmd appops get {APP}").splitlines() if re.search("PROJECT_MEDIA|MANAGE_EXT|WRITE_SETTINGS|RESTRICTED", l)])
say("not own file   ", do("files", name="before.txt"))
sh(f"am start -n {APP}/trial.Ask"); time.sleep(8)
say("capture        ", do("capture"), "| on the screen:", texts()[:6]); shot("0-capture")
say("settings app   ", do("suspend"))

def by_hand(name):
    """The switch in Android's settings, as a person finds it."""
    global taps
    say(f"\n== Without ADB: the accessibility service, switched on by hand, {name}")
    say("restricted op  ", sh(f"cmd appops get {APP} ACCESS_RESTRICTED_SETTINGS").splitlines(), "| source",
        [l.strip() for l in sh(f"dumpsys package {APP}").splitlines() if re.search("installerPackageName|packageSource|initiating", l)])
    sh("settings delete secure enabled_accessibility_services"); time.sleep(1); taps = 0
    settings("android.settings.ACCESSIBILITY_SETTINGS", "Accessibility"); shot("6-accessibility")
    say("  shows        ", texts()[:20])
    tap("Trial tablet service", scroll=6) or tap("Downloaded apps", scroll=4) and tap("Trial tablet service", scroll=4)
    shot("7-service"); say("  shows        ", texts()[:20])
    tap("Use Trial tablet service", scroll=1); time.sleep(1); shot("8-question")
    say("  shows        ", texts()[:20])
    tap("Allow", scroll=1); time.sleep(2)
    say("state          ", do("state"), "| taps", taps)


ONLY = os.environ.get("ONLY")
if not ONLY:
    by_hand("installed over ADB")
    say("pictures       ", do("pictures"))
if API not in ("30", "31", "32"):
    # Android 13 and later: an app from a file is held back. What about one that Android's assistant installed?
    sh("rm -f /data/local/tmp/t.apk"); adb("push", sys.argv[1], "/data/local/tmp/t.apk")
    for name, options in (("as by Android's assistant", "-i com.android.managedprovisioning --package-source 0"),
                          ("as a file from the browser", "--package-source 4")):
        say("install        ", sh(f"pm install -r {options} /data/local/tmp/t.apk", wait=90)[-300:])
        by_hand(name)
if ONLY: sys.exit()

taps = 0
say("\n== Wireless debugging on, by the device owner")
say("asked          ", do("global", name="adb_wifi_enabled", value="1"))
time.sleep(3)
say("dialog         ", texts()); shot("1-network")
if find("Allow", 1) or find("Always allow.*", 1): tap("Always allow.*"); tap("Allow")
time.sleep(3)
say("after the tap  ", do("state"), "| taps", taps)
say("listens on     ", repr(sh("getprop service.adb.tls.port")))
say("over mDNS      ", do("find", type="_adb-tls-connect._tcp"))

say("\n== The way to the pairing code")
sh("am start -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS"); time.sleep(4)
say("developer page ", texts()[:6])
# The page with the build number shows the running time and never comes to rest, so its seven taps are not made
# here: this is what they do, and they are counted.
sh("settings put global development_settings_enabled 1"); taps += 7
settings("android.settings.APPLICATION_DEVELOPMENT_SETTINGS", "Developer options", "--es :settings:fragment_args_key toggle_adb_wireless")
tap("Wireless debugging", scroll=12); shot("4-wireless")
tap("Pair device with pairing code", scroll=2); time.sleep(3)
page = texts(); shot("5-code")
say("  shows        ", page)
code = next((t for t in page if re.fullmatch(r"\d{6}", t)), None)
pairs = [int(m) for t in page for m in re.findall(r"\d+\.\d+\.\d+\.\d+:(\d+)", t)]
say("code", bool(code), "ports", pairs, "| taps", taps, "and six digits to type")
say("pairing by mDNS", do("find", type="_adb-tls-pairing._tcp"))
port = int(sh("getprop service.adb.tls.port") or 0) or int((re.search(r"port=(\d+)", do("find", type="_adb-tls-connect._tcp")) or [0, 0])[1] or 0)
say("app to loopback", [(p, do("connect", port=p)) for p in {*pairs, port} if p])

say("\n== Pairing over the tablet's own loopback (adb forward ends at 127.0.0.1 on the tablet)")
if code and pairs:
    pair = next((p for p in reversed(pairs) if p != port), pairs[-1])
    adb("forward", "tcp:47001", f"tcp:{pair}")
    say("pair           ", run("adb", "pair", "127.0.0.1:47001", code))
    time.sleep(2)
    adb("forward", "tcp:47002", f"tcp:{port}")
    say("connect        ", run("adb", "connect", "127.0.0.1:47002")); time.sleep(3)
    over = lambda text: run("adb", "-s", "127.0.0.1:47002", "shell", text)
    say("who            ", over("id"))
    say("media          ", over(f"cmd appops set {APP} PROJECT_MEDIA allow") or "accepted")
    say("secure         ", over(f"pm grant {APP} android.permission.WRITE_SECURE_SETTINGS") or "accepted")
    say("rights         ", do("state"))
    say("service on     ", do("secure")); time.sleep(3)
    say("               ", do("state"))
    say("cmd adb        ", over("cmd adb help")[:600])
    say("may clear keys ", [l.strip() for l in over("dumpsys package com.android.shell").splitlines() if "MANAGE_DEBUGGING" in l][:2])

say("\n== A crash in the middle: the tablet restarts while debugging is on")
run("adb", "disconnect")
adb("reboot"); time.sleep(20); run("adb", "-s", MAIN, "wait-for-device", wait=180)
for _ in range(60):
    if sh("getprop sys.boot_completed") == "1": break
    time.sleep(3)
time.sleep(20)
say("after restart  ", do("state"), "| listens on", repr(sh("getprop service.adb.tls.port")))
say("appops kept    ", [l for l in sh(f"cmd appops get {APP}").splitlines() if re.search("PROJECT_MEDIA|MANAGE_EXT|WRITE_SETTINGS|RESTRICTED", l)])
sh(f"am start -n {APP}/trial.Ask"); time.sleep(8)
say("capture again  ", do("capture"), "| on the screen:", texts()[:4])
found = do("find", type="_adb-tls-connect._tcp"); say("over mDNS      ", found)
again = int(sh("getprop service.adb.tls.port") or 0) or int((re.search(r"port=(\d+)", found) or [0, 0])[1] or 0)
if not again:
    say("on again       ", do("global", name="adb_wifi_enabled", value="1")); time.sleep(4)
    say("asks again     ", texts()[:8]); found = do("find", type="_adb-tls-connect._tcp"); say("               ", found)
    again = int((re.search(r"port=(\d+)", found) or [0, 0])[1] or 0)

say("\n== Forbidden again, as Guppy does it")
subprocess.Popen(["adb", "-s", MAIN, "shell", f"am broadcast --receiver-foreground -n {APP}/trial.Commands --es do lock --ei port {again or 1}"],
                 stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
time.sleep(14)
for _ in range(4):
    answer = do("log")
    if "ms open" in answer: break
    run("adb", "kill-server"); run("adb", "start-server"); time.sleep(4)
say(answer)



log.close()
