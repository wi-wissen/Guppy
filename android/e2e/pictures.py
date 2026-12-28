#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The pictures of apps on the home page: a tablet with the standard list, each app with content that is made here.

    pictures.py [brave] [fossify] [localsend] [tooncraft] [procraft]      without a name all of them

    GUPPY_APK       the test build
    GUPPY_OUT       directory for the pictures (default: e2e-out): app-<name>.webp and app-<name>-dark.webp, 1280x800.
                    ToonCraft and ProCraft are always dark, so there is one picture of each.

For a fresh tablet emulator (Android 13 or later, for the language of an app) with internet. Needs Pillow. It is no test,
it only says when a picture could not be taken. Look at the pictures before they go to docs/screenshots/app.
"""
import http.server
import io
import math
import os
import pathlib
import random
import re
import sys
import tempfile
import threading
import time

from PIL import Image, ImageDraw, ImageFilter

from tablet import OUT, adb, check, end, find, on_top, reset_done, said, set_up, shell, standard_without, state, tap, until

BRAVE, GALLERY, LOCALSEND = "com.brave.browser", "org.fossify.gallery", "org.localsend.localsend_app"
TOONCRAFT, PROCRAFT = "io.github.artcraftandroid.tooncraft", "io.github.artcraftandroid.procraft"
APPS = {"localsend": LOCALSEND, "fossify": GALLERY, "brave": BRAVE, "tooncraft": TOONCRAFT, "procraft": PROCRAFT}
# What each of them is called in the standard list.
LISTED = {"localsend": "localsend", "fossify": "gallery", "brave": "browser", "tooncraft": "animation", "procraft": "painting"}
SITE = "www.teichprojekt.example"  # names that end in .example belong to nobody
ALBUM = "Teichprojekt"


# --- Drawings, so that nobody's photos are needed

def blend(one, two, share):
    return tuple(round(a + (b - a) * share) for a, b in zip(one, two))


def canvas(top, bottom, width=1600, height=1200):
    picture = Image.new("RGB", (width, height))
    draw = ImageDraw.Draw(picture)
    for y in range(height):
        draw.line((0, y, width, y), fill=blend(top, bottom, y / height))
    return picture, draw


def fish(draw, x, y, size, colour, right):
    way = 1 if right else -1
    dark = blend(colour, (20, 30, 50), 0.25)
    draw.polygon([(x - way * size * 0.8, y), (x - way * size * 1.5, y - size * 0.5), (x - way * size * 1.3, y), (x - way * size * 1.5, y + size * 0.5)], fill=dark)
    draw.polygon([(x - way * size * 0.3, y - size * 0.35), (x + way * size * 0.1, y - size * 0.8), (x + way * size * 0.4, y - size * 0.3)], fill=dark)
    draw.ellipse((x - size, y - size * 0.5, x + size, y + size * 0.5), fill=colour)
    eye = x + way * size * 0.65
    draw.ellipse((eye - size * 0.1, y - size * 0.2, eye + size * 0.1, y), fill="white")
    draw.ellipse((eye - size * 0.05, y - size * 0.15, eye + size * 0.05, y - size * 0.05), fill=(20, 30, 50))


def water(luck):
    picture, draw = canvas((120, 205, 220), (15, 70, 110))
    for _ in range(9):
        x = luck.randrange(1600)
        for step in range(60):
            sway = math.sin(step / 7 + x) * 25
            y = 1200 - step * luck.choice((6, 7, 8))
            draw.ellipse((x + sway - 14, y - 14, x + sway + 14, y + 14), fill=(30, 120 + step, 90))
    for _ in range(luck.randrange(3, 7)):
        colour = luck.choice([(245, 130, 31), (255, 176, 0), (230, 80, 60), (240, 240, 235)])
        fish(draw, luck.randrange(200, 1400), luck.randrange(200, 950), luck.randrange(70, 190), colour, luck.random() < 0.5)
    for _ in range(25):
        x, y, r = luck.randrange(1600), luck.randrange(1100), luck.randrange(5, 18)
        draw.ellipse((x - r, y - r, x + r, y + r), outline=(220, 245, 250), width=3)
    return picture


def hills(luck):
    evening = luck.random() < 0.5
    picture, draw = canvas((250, 170, 110) if evening else (130, 190, 240), (255, 225, 170) if evening else (225, 240, 250))
    x = luck.randrange(300, 1300)
    draw.ellipse((x - 90, 220, x + 90, 400), fill=(255, 240, 190))
    for layer in range(4):
        colour = blend((120, 160, 150), (30, 90, 60), layer / 3)
        phase, wide = luck.random() * 6, luck.randrange(180, 330)
        draw.polygon([(0, 1200), *((px, 560 + layer * 120 + math.sin(px / wide + phase) * 70) for px in range(0, 1601, 10)), (1600, 1200)], fill=colour)
    draw.ellipse((350, 960, 1250, 1130), fill=blend((130, 190, 240), (250, 170, 110), 0.3 if evening else 0))
    return picture


def lily(luck):
    picture, draw = canvas((40, 110, 120), (20, 70, 90))
    for _ in range(9):
        x, y, r = luck.randrange(1600), luck.randrange(1200), luck.randrange(110, 230)
        notch = luck.randrange(360)
        draw.pieslice((x - r, y - r * 0.6, x + r, y + r * 0.6), notch, notch + 325, fill=(60, luck.randrange(130, 170), 80))
    x, y = luck.randrange(600, 1000), luck.randrange(500, 700)
    colour = luck.choice([(250, 200, 220), (255, 250, 240), (250, 225, 140)])
    for ring, long in ((12, 260), (9, 180)):
        for at in range(ring):
            turn = at / ring * math.tau + long
            tip = (x + math.cos(turn) * long, y + math.sin(turn) * long * 0.75)
            side = [(x + math.cos(turn + way) * long * 0.6, y + math.sin(turn + way) * long * 0.45) for way in (-0.28, 0.28)]
            draw.polygon([(x, y), side[0], tip, side[1]], fill=blend(colour, (200, 120, 160), 0.25 if long == 260 else 0))
    draw.ellipse((x - 50, y - 40, x + 50, y + 40), fill=(255, 190, 40))
    return picture


def drawings():
    luck = random.Random(7)
    return [kind(luck).filter(ImageFilter.GaussianBlur(1)) for kind in (water, lily, hills, water, hills, lily, water, hills, water, lily, hills, water)]


# --- A website of the school, for a browser that asks for everything by way of this program

PAGE = """<!doctype html><html lang="de"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Unser Teich – Projekt der 6b</title><style>
:root{color-scheme:light dark;--a:#1b2b4b;--b:#f2f4f8;--c:#fff}
@media(prefers-color-scheme:dark){:root{--a:#e8ecf4;--b:#141a26;--c:#202939}}
*{box-sizing:border-box}body{margin:0;font:18px/1.5 system-ui,sans-serif;color:var(--a);background:var(--b)}
header{height:280px;background:url(/0.jpg) center/cover;display:flex;align-items:end}
h1{margin:0;padding:24px 48px;width:100%;color:#fff;font-size:44px;line-height:1.1;background:linear-gradient(transparent,#0b1e33cc)}
h1 small{display:block;font-size:19px;font-weight:400;margin-top:8px}
main{padding:28px 48px;display:grid;grid-template-columns:repeat(3,1fr);gap:24px}
article{background:var(--c);border-radius:18px;overflow:hidden}article img{width:100%;height:150px;object-fit:cover;display:block}
h2{font-size:22px;margin:0 0 6px}div{padding:16px 20px 20px}p{margin:0}</style>
<header><h1>Unser Teich<small>Ein Projekt der Klasse 6b</small></h1></header><main>
<article><img src="/3.jpg"><div><h2>Wer lebt im Teich?</h2><p>Karpfen, Rotfeder und Moderlieschen: So erkennst du sie an Flossen und Maul.</p></div></article>
<article><img src="/1.jpg"><div><h2>Pflanzen am Ufer</h2><p>Die Seerose hält das Wasser kühl. Miss selbst nach: im Schatten und in der Sonne.</p></div></article>
<article><img src="/2.jpg"><div><h2>Das Teichtagebuch</h2><p>Jede Woche ein Bild von derselben Stelle. Was hat sich seit dem Herbst verändert?</p></div></article></main></html>"""


class Web(http.server.BaseHTTPRequestHandler):
    pictures, asked = [], []

    def do_GET(self):
        path = self.path.removeprefix(f"http://{SITE}")
        found = re.fullmatch(r"/(\d+)\.jpg", path)
        if path == "/":
            Web.asked.append(path)
            self.answer("text/html; charset=utf-8", PAGE.encode())
        elif found and int(found[1]) < len(Web.pictures):
            data = io.BytesIO()
            Web.pictures[int(found[1])].resize((1200, 900)).save(data, "JPEG", quality=88)
            self.answer("image/jpeg", data.getvalue())
        else:
            self.send_error(404)

    def do_CONNECT(self):
        self.send_error(502)

    def answer(self, kind, data):
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *_):
        pass


def screen():
    return Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", raw=True))).convert("RGB")


def take(name):
    picture = screen()
    if picture.width < picture.height:
        check(f"{name} is wide", False, picture.size)
    picture.resize((1280, 800), Image.LANCZOS).save(f"{OUT}/{name}.webp", quality=85, method=6)
    print(f"note  {name}: {said()}", flush=True)


def german(package):
    shell(f"cmd locale set-app-locales {package} --user 0 --locales de-DE")


def start(package):
    shell(f"am force-stop {package}; monkey -p {package} -c android.intent.category.LAUNCHER 1")
    check(f"{package} opens", until(lambda: on_top(package), 40), shell("dumpsys activity activities | grep -m1 ResumedActivity"))
    time.sleep(6)


def brave(name):
    shell(f"pm clear {BRAVE}")  # one tab only
    german(BRAVE)
    before = len(Web.asked)
    shell(f"am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -p {BRAVE} -d 'http://{SITE}/'")
    for _ in range(6):  # it greets everybody whose data are empty
        if until(lambda: len(Web.asked) > before, 12):
            break
        text = shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null; cat /sdcard/ui.xml")
        button = re.search(r'resource-id="[^"]*:id/onboarding_(?:later|continue|start_browsing)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', text)
        if button:
            left, top, right, bottom = map(int, button.groups())
            shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
        else:
            print("note  no greeting:", said(), flush=True)
    check("the page is there", len(Web.asked) > before, said())
    time.sleep(8)
    take(name)


def fossify(name):
    start(GALLERY)
    album = until(lambda: find(ALBUM), 20) and find(ALBUM)
    if check("the album is there", album, said()):
        shell(f"input tap {album.x} {album.y}")
    time.sleep(5)
    take(name)


def localsend(name):
    start(LOCALSEND)
    check("LocalSend is in the network", until(lambda: any(word.startswith("#") for word in said()), 30), said())
    time.sleep(3)
    take(name)


# Where ToonCraft 0.0.2 has things on a tablet with 2560x1600: it tells nobody their names.
ORANGE, AMBER, BLUE, GREEN, WHITE, BLACK = (1746, 1250), (1821, 1250), (2201, 1327), (1974, 1400), (1640, 256), (1640, 876)
COLOUR, BRUSH, FILL, TIMELINE = (2510, 150), (50, 350), (50, 650), (2510, 1550)


def touch(place, wait=1.5):
    shell(f"input tap {place[0]} {place[1]}")
    time.sleep(wait)


def line(points, speed=250):
    # Piece by piece, there and back: the emulator loses the end of each movement, and the colour would run out.
    for way in (points, points[::-1]):
        shell("; ".join(f"input swipe {a[0]} {a[1]} {b[0]} {b[1]} {speed}" for a, b in zip(way, way[1:])))
    time.sleep(1)


def round_(x, y, wide, high, parts):
    return [(round(x + wide * math.cos(at / parts * math.tau)), round(y + high * math.sin(at / parts * math.tau))) for at in range(parts + 1)]


def tooncraft(name):
    """A fish, drawn as a pupil would: lines with the brush, then colours into them."""
    start(TOONCRAFT)
    for place, wait in (((2510, 50), 5), ((1390, 1354), 10), ((755, 1250), 4)):  # "+", "Create", "Skip"
        touch(place, wait)

    def colour(which):
        touch(COLOUR)
        touch(which)
        touch(COLOUR)

    touch(BRUSH)  # opens the brushes
    touch((692, 300))  # "Plain Round"
    touch(BRUSH)
    colour(BLUE)
    touch(FILL)
    touch((1280, 800), 4)
    touch(BRUSH)
    colour(GREEN)
    for x in (380, 520, 2130):
        line([(round(x + 40 * math.sin(at * 1.3)), 1380 - at * 75) for at in range(8 if x != 520 else 5)])
    colour(BLACK)
    line(round_(1330, 780, 430, 240, 20))
    line([(910, 720), (640, 540), (720, 780), (640, 1020), (910, 840)])
    line([(1180, 550), (1330, 400), (1480, 550)])
    touch(FILL)
    colour(ORANGE)
    touch((1330, 780), 4)
    colour(AMBER)
    touch((780, 780), 4)
    touch((1330, 490), 4)
    touch(BRUSH)
    colour(WHITE)
    line(round_(1560, 700, 28, 28, 6))
    for x, y in ((1880, 640), (1960, 500), (1900, 360)):
        line(round_(x, y, 14, 14, 4))
    colour(BLACK)
    line([(1568, 700), (1572, 704)])
    line([(1610, 880), (1660, 890), (1700, 860)])
    touch(TIMELINE, 3)
    for _ in range(5):
        tap("Duplicate")
    take(name)


# The same for ProCraft 0.0.9. The colours are those under the colour wheel.
CANVAS, SCREEN_SIZE, PAINT = (2476, 65), (2050, 320), (2434, 43)
BASICS = {name: (1840 + 72 * column, 1067 + 72 * row) for name, column, row in (
    ("white", 0, 0), ("black", 9, 0), ("orange", 1, 1), ("amber", 2, 1), ("green", 3, 1), ("teal", 4, 1), ("sky", 5, 2))}


def procraft(name):
    """The same fish, painted: broad strokes, no lines around."""
    start(PROCRAFT)
    time.sleep(10)
    touch(CANVAS, 5)
    touch(SCREEN_SIZE, 15)

    def brush(colour, size):
        """The size is where the slider on the left stands: 380 is the broadest, 680 the finest."""
        touch(PAINT, 2.5)
        touch(BASICS[colour])
        touch(PAINT, 2.5)
        shell("input swipe 50 650 50 250 500")
        if size > 380:
            shell(f"input swipe 50 380 50 {size + 26} 800")
        time.sleep(1)

    def fill(points, step=38):
        """Around it and then across. The points are where the middle of the brush goes."""
        line([*points, points[0]])
        for y in range(min(y for _, y in points) + step, max(y for _, y in points), step):
            cuts = [a[0] + (y - a[1]) * (b[0] - a[0]) / (b[1] - a[1]) for a, b in zip(points, [*points[1:], points[0]]) if min(a[1], b[1]) <= y < max(a[1], b[1])]
            cuts = sorted(map(round, cuts))
            for left, right in zip(cuts[::2], cuts[1::2]):
                if right - left > 20:
                    line([(left, y), (right, y)])

    brush("sky", 380)
    # A stroke may end on the slider but not begin there. The app misses some, so whatever is still white is painted again.
    strokes = [(a, b, y) for y in range(130, 1580, 60) for a, b in ((720, 5), (620, 1340), (1240, 1960), (1860, 2555))]
    for _ in range(6):
        now = screen()
        strokes = [(a, b, y) for a, b, y in strokes if any(now.getpixel((x, y))[0] > 200 for x in range(max(min(a, b), 140), max(a, b) - 30, 60))]
        if not strokes:
            break
        for a, b, y in strokes:
            shell(f"input swipe {a} {y} {b} {y} 400")
        time.sleep(3)
    check("the water is painted", not strokes, strokes)
    take("app-pc1")
    brush("teal", 470)
    for x, tall in ((330, 9), (2200, 7), (2330, 10)):
        line([(round(x + 45 * math.sin(at * 1.2)), 1530 - at * 85) for at in range(tall)])
    brush("green", 470)
    for x, tall in ((230, 6), (430, 5), (2080, 4)):
        line([(round(x + 45 * math.sin(at * 1.2 + 2)), 1530 - at * 85) for at in range(tall)])
    brush("amber", 447)
    fill([(960, 800), (700, 560), (610, 600), (700, 820), (610, 1040), (700, 1080), (960, 860)])
    fill([(1150, 600), (1290, 420), (1460, 440), (1520, 620)])
    fill([(1200, 1060), (1240, 1210), (1370, 1180), (1420, 1060)])
    brush("orange", 447)
    fill(round_(1360, 830, 420, 230, 24)[:-1])
    brush("amber", 520)
    for x in (1080, 1220, 1360):
        for y in (740, 850, 960):
            line([(x + 30, y - 40), (x, y), (x + 30, y + 40)])
    brush("white", 447)
    line(round_(1610, 770, 22, 22, 6))
    brush("white", 520)
    for x, y, r in ((1900, 700, 34), (1985, 560, 26), (1920, 430, 18), (2010, 320, 26)):
        line(round_(x, y, r, r, 8), 70)      # a slow finger would pick up the colour
    brush("black", 500)
    line(round_(1622, 770, 8, 8, 4))
    brush("black", 520)
    line([(1690, 900), (1650, 930), (1600, 935)])
    take(name)


names = sys.argv[1:] or list(APPS)
wanted = {APPS[name] for name in names}
others = standard_without(*(LISTED[name] for name in names))
set_up({"device.json": {"room": "Bio", "number": "07"}, "admin.json": {"password": "e2e-password"}, "android.json": {"remove": others}}, os.environ["GUPPY_APK"], standard=True)
until(reset_done, 180)
before = state().get("reset_time")
if not check("the apps are there", until(lambda: wanted <= {it.removeprefix("package:") for it in shell("pm list packages --user 0").split()}, 1200), shell("logcat -d -s Guppy:* | tail -20")):
    end()
until(lambda: state().get("reset_time") != before and reset_done(), 240)  # nobody has used the tablet, so it resets once more
time.sleep(5)

Web.pictures = drawings()
web = http.server.ThreadingHTTPServer(("0.0.0.0", 0), Web)
threading.Thread(target=web.serve_forever, daemon=True).start()
folder = pathlib.Path(tempfile.mkdtemp())
shell(f"mkdir -p /sdcard/Pictures/{ALBUM}")
for number, picture in enumerate(Web.pictures):
    picture.save(folder / f"Teich-{number + 1:02}.jpg", quality=90)
    adb("push", str(folder / f"Teich-{number + 1:02}.jpg"), f"/sdcard/Pictures/{ALBUM}/")
shell("content call --uri content://media --method scan_volume --arg external_primary")
shell(f"settings put global http_proxy 10.0.2.2:{web.server_port}")
for package in wanted:
    german(package)
for ending, night in (("", "no"), ("-dark", "yes")):
    shell(f"cmd uimode night {night}")
    time.sleep(3)
    for name, picture in (("localsend", localsend), ("fossify", fossify), ("brave", brave)):
        if name in names:
            picture(f"app-{name}{ending}")
if "tooncraft" in names:
    tooncraft("app-tooncraft")
if "procraft" in names:
    procraft("app-procraft")
end()
