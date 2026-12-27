#!/usr/bin/env python3
"""Trial: GeoGebra as the only thing in the kiosk."""
import base64, os, re, struct, time, zlib
from tablet import APP, Picture, adb, check, end, on_top, reset_done, said, say, set_up, shell, state, until, hook
import webpages, tablet
PLAIN, EXAM = "https://www.geogebra.org/calculator", "https://www.geogebra.org/calculator?examMode=mms"
def look(name):
    picture = Picture()
    step = max(1, picture.width // 400)
    rows = b"".join(b"\0" + b"".join(bytes(picture.at(x, y)) for x in range(0, picture.width - step, step)) for y in range(0, picture.height - step, step))
    width = len(range(0, picture.width - step, step))
    def part(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    data = b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", width, len(rows) // (width * 3 + 1), 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows, 9)) + part(b"IEND", b"")
    text = base64.b64encode(data).decode()
    print(f"PICTURE {name}", flush=True)
    for at in range(0, len(text), 4000):
        print("PIX " + text[at:at + 4000], flush=True)




def opens(name, wait=35):
    shell(f"am broadcast -n {APP}/.E2eWebReceiver --ez close true"); shell("input keyevent KEYCODE_HOME"); time.sleep(2)
    node = tablet.find(name); shell(f"input tap {node.x} {node.y}") if node else print("NOT THERE", said())
    time.sleep(wait); print("STATE", name, "window:", on_top("WebAppActivity"), said()[:25], flush=True)
def size(at): print("SIZE", at, shell(f"du -sk /data/data/{APP}/app_webview_web /data/data/{APP}/cache 2>/dev/null").split(), flush=True)
def net(on):
    for tool in ("iptables", "ip6tables"):
        shell(f"{tool} -{'D' if on else 'I'} OUTPUT ! -o lo -p tcp ! --sport 5555 -j REJECT; {tool} -{'D' if on else 'I'} OUTPUT ! -o lo -p udp -j REJECT")
    time.sleep(5)
    print("NET", on, shell("echo | nc -w 4 www.geogebra.org 80 >/dev/null 2>&1; echo by name $?; echo | nc -w 4 1.1.1.1 80 >/dev/null 2>&1; echo by number $?").split(), flush=True)
def tap(name):
    node = tablet.find(name)
    print("TAP", name, bool(node), flush=True)
    if node: shell(f"input tap {node.x} {node.y}"); time.sleep(1)
def at(x, y):
    picture = Picture(); shell(f"input tap {int(picture.width * x)} {int(picture.height * y)}"); time.sleep(2)
FIELD = (0.17, 0.145)
set_up({"device.json": {"room": "e2e", "number": "11"}, "admin.json": {"password": "e2e-password"},
        "desktop.json": {"bookmarks": [{"title": "Rechner", "url": PLAIN}, {"title": "Pruefung", "url": EXAM}]},
        "android.json": {"kiosk": {"enabled": True, "web_apps": [PLAIN, EXAM]}}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 120), state()); time.sleep(5)
print("WEBVIEW", shell("dumpsys webviewupdate | grep -i 'Current WebView'"))
tablet.root(); net(True)
say("Saving"); opens("Rechner", 45); at(*FIELD); shell("input text '7'"); time.sleep(2)
at(0.033, 0.075); tap("Save to your computer"); look("saving 1"); time.sleep(3); look("saving 2"); print("STATE", said()[:60]); print("STATE files", shell("ls -la /sdcard/Download").split("\n"))
say("Online"); at(0.033, 0.075); tap("Save online"); time.sleep(8); look("online"); print("STATE online", on_top("WebAppActivity"), said()[:80]); print("STATE front", shell("dumpsys activity activities | grep ResumedActivity").strip())
for name in ("Sign in", "SIGN IN", "Log in", "Continue"):
    if name in said(): tap(name); time.sleep(10); look("after " + name); print("STATE after", name, on_top("WebAppActivity"), said()[:60], shell("dumpsys activity activities | grep ResumedActivity").strip()); break
say("Exam menu"); opens("Rechner", 40); at(0.033, 0.075); tap("Exam Mode"); time.sleep(4); look("exam menu"); print("STATE exam", said()[:80])
end()
