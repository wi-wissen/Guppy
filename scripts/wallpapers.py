#!/usr/bin/env python3
# SPDX-License-Identifier: CC0-1.0
"""Draws Guppy's own wallpapers: large, calm shapes under water, each for the light and the dark theme.

    pip install numpy pillow
    scripts/wallpapers.py [--only reef] [--out android/app/src/main/assets/wallpapers]

Every shape is a signed distance (negative inside), so edges and shadows are smooth at any size and the same
bytes come out on every run. The names under the pictures are strings of the app (wallpaper_<id>).
"""

import argparse
import pathlib

import numpy as np
from PIL import Image

WIDTH, HEIGHT = 2560, 1600
Y, X = np.mgrid[0:HEIGHT, 0:WIDTH].astype(np.float32)
X, Y = X + 0.5, Y + 0.5


def rgb(text):
    return np.array([int(text[i:i + 2], 16) for i in (1, 3, 5)], np.float32) / 255


# --- Distances ------------------------------------------------------------------


def turned(cx, cy, degrees):
    """The coordinates seen from a shape in its middle, turned clockwise."""
    a = np.deg2rad(degrees)
    dx, dy = X - cx, Y - cy
    return dx * np.cos(a) + dy * np.sin(a), dy * np.cos(a) - dx * np.sin(a)


def circle(cx, cy, r):
    return np.hypot(X - cx, Y - cy) - r


def ellipse(cx, cy, a, b, degrees=0):
    x, y = turned(cx, cy, degrees)
    k = np.hypot(x / a, y / b)
    return k * (k - 1) / np.maximum(np.hypot(x / a ** 2, y / b ** 2), 1e-6)


def box(cx, cy, w, h, r, degrees=0):
    x, y = turned(cx, cy, degrees)
    qx, qy = np.abs(x) - w / 2 + r, np.abs(y) - h / 2 + r
    return np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - r


def cookie(cx, cy, r, lobes, depth, degrees=0):
    """The scalloped circles of Material."""
    x, y = turned(cx, cy, degrees)
    edge = r * (1 + depth * np.cos(lobes * np.arctan2(y, x)))
    return (np.hypot(x, y) - edge) * 0.93


def below(line):
    """Everything under a line y = line(x)."""
    height = line(X[0])
    steep = np.gradient(height)
    return (height - Y) / np.sqrt(1 + steep ** 2)


def polygon(points):
    """Smooth closed outline through the points (Catmull-Rom)."""
    p = np.array(points, np.float32)
    n, outline = len(p), []
    for i in range(n):
        a, b, c, d = p[i - 1], p[i], p[(i + 1) % n], p[(i + 2) % n]
        for t in np.linspace(0, 1, 14, endpoint=False):
            outline.append(0.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t ** 2 + (3 * b - a - 3 * c + d) * t ** 3))
    x0, y0 = np.floor(np.min(outline, 0)) - 140
    x1, y1 = np.ceil(np.max(outline, 0)) + 140
    result = np.full(X.shape, 1e4, np.float32)
    window = np.s_[max(int(y0), 0):max(int(y1), 0), max(int(x0), 0):max(int(x1), 0)]
    x, y = X[window], Y[window]
    if not x.size:
        return result
    distance, inside = np.full(x.shape, 1e9, np.float32), np.zeros(x.shape, bool)
    for i, a in enumerate(outline):
        b = outline[i - 1]
        ex, ey = b[0] - a[0], b[1] - a[1]
        t = np.clip(((x - a[0]) * ex + (y - a[1]) * ey) / max(ex * ex + ey * ey, 1e-6), 0, 1)
        distance = np.minimum(distance, (x - a[0] - ex * t) ** 2 + (y - a[1] - ey * t) ** 2)
        crosses = (a[1] > y) != (b[1] > y)
        if ey != 0:
            inside ^= crosses & (x < ex * (y - a[1]) / ey + a[0])
    result[window] = np.where(inside, -1, 1) * np.sqrt(distance)
    return result


# --- Painting -------------------------------------------------------------------


class Picture:
    def __init__(self, top, bottom, tilt=0.25):
        t = np.clip((Y / HEIGHT + tilt * (X / WIDTH - 0.5)), 0, 1)[..., None]
        t = t * t * (3 - 2 * t)
        self.pixels = rgb(top) * (1 - t) + rgb(bottom) * t

    def fill(self, distance, color, to=None, alpha=1.0, shadow=0.0, angle=90):
        """Paints a shape; [to] ends a gradient across it, [shadow] is the darkness of a soft shadow."""
        if shadow:
            s = np.concatenate([np.repeat(distance[:1], 18, axis=0), distance[:-18]])
            dark = shadow * np.clip(1 - s / 70, 0, 1) ** 2
            self.pixels *= (1 - dark * (distance > -2))[..., None]
        cover = np.clip(0.5 - distance, 0, 1) * alpha
        paint = rgb(color)
        if to is not None:
            inside = distance < 0.5
            if inside.any():
                a = np.deg2rad(angle)
                along = X * np.cos(a) + Y * np.sin(a)
                low, high = along[inside].min(), along[inside].max()
                t = np.clip((along - low) / max(high - low, 1), 0, 1)[..., None]
                paint = rgb(color) * (1 - t) + rgb(to) * t
        self.pixels += (paint - self.pixels) * cover[..., None]

    def glow(self, cx, cy, r, color, alpha):
        d = np.clip(1 - np.hypot(X - cx, Y - cy) / r, 0, 1) ** 2 * alpha
        self.pixels += (rgb(color) - self.pixels) * d[..., None]

    def save(self, path):
        # A little noise against visible steps in the gradients.
        noise = np.random.default_rng(1).uniform(-0.5, 0.5, self.pixels.shape[:2])[..., None]
        image = Image.fromarray(np.clip(self.pixels * 255 + noise + 0.5, 0, 255).astype(np.uint8))
        image.save(path, "WEBP", quality=82, method=6)


def bubbles(picture, places, color, alpha):
    for x, y, r in places:
        ring = np.abs(circle(x, y, r)) - max(r * 0.035, 2)
        picture.fill(circle(x, y, r), color, alpha=alpha * 0.35)
        picture.fill(ring, color, alpha=alpha)
        picture.fill(ellipse(x - r * 0.38, y - r * 0.42, r * 0.22, r * 0.12, -40), color, alpha=min(1, alpha * 1.6))


def fish(picture, cx, cy, size, body, light, fin, eye, flip=1):
    """The goldfish: a round body with a wide, soft tail."""
    def at(points):
        return [(cx + flip * x * size, cy + y * size) for x, y in points]
    tail = [(-0.72, 0.0), (-1.25, -0.62), (-1.9, -0.86), (-2.12, -0.62), (-1.74, -0.2), (-1.62, 0.02),
            (-1.8, 0.28), (-2.06, 0.72), (-1.8, 0.98), (-1.2, 0.64)]
    picture.fill(polygon(at(tail)), fin, body, shadow=0.16, angle=0 if flip > 0 else 180)
    picture.fill(polygon(at([(0.45, -0.55), (0.0, -1.12), (-0.72, -1.2), (-0.86, -0.92), (-0.66, -0.4)])), fin, body)
    picture.fill(polygon(at([(-0.05, 0.55), (-0.3, 1.05), (-0.72, 1.12), (-0.74, 0.8), (-0.5, 0.4)])), fin, body)
    shape = polygon(at([(1.06, 0.02), (0.82, -0.42), (0.3, -0.7), (-0.3, -0.62), (-0.86, -0.2), (-0.95, 0.06),
                        (-0.8, 0.28), (-0.3, 0.62), (0.3, 0.68), (0.82, 0.42)]))
    picture.fill(shape, body, light, shadow=0.12)
    picture.fill(polygon(at([(0.22, 0.08), (-0.1, 0.0), (-0.52, 0.12), (-0.62, 0.36), (-0.34, 0.44), (0.06, 0.34)])), fin, alpha=0.75)
    picture.fill(circle(cx + flip * 0.66 * size, cy - 0.14 * size, 0.115 * size), "#FFFFFF")
    picture.fill(circle(cx + flip * 0.69 * size, cy - 0.13 * size, 0.07 * size), eye)


def wave(base, *parts):
    return lambda x: base + sum(h * np.sin(2 * np.pi * x / length + phase) for h, length, phase in parts)


# --- The collection ---------------------------------------------------------------


def goldfish(dark):
    # Small and high enough to stand free between the clock and the apps, also in portrait, which shows x 780 to 1780.
    p = Picture("#24386A", "#0B1220") if dark else Picture("#DCE9FF", "#A9C6F5")
    p.glow(1850, 100, 1500, "#4B6CB8" if dark else "#FFFFFF", 0.55)
    p.fill(cookie(1400, 400, 330, 12, 0.045, 8), "#2C4580" if dark else "#C3D8FC", "#1B2B4B" if dark else "#8FB4F0", shadow=0.16)
    p.fill(below(wave(1370, (60, 2100, 0.4), (24, 900, 1.8))), "#1B2B4B" if dark else "#7FA6E6", "#0F1829" if dark else "#5E8AD6", shadow=0.12)
    bubbles(p, [(2330, 330, 62), (2230, 190, 34), (2425, 180, 24), (640, 1060, 46), (560, 930, 24)], "#A9C2F5" if dark else "#FFFFFF", 0.5)
    fish(p, 1440, 385, 150, "#F5821F", "#FFB000", "#E0600B" if dark else "#F06A10", "#1B2B4B")
    return p


def reef(dark):
    p = Picture("#0E4A58", "#04141F") if dark else Picture("#D3F4F1", "#8FD9D8")
    p.glow(700, -100, 1700, "#2C8C94" if dark else "#FFFFFF", 0.6)
    layers = [("#0C3C4A", "#08303C", 1060, 0.0), ("#0A2F3B", "#06222C", 1230, 2.1), ("#061D27", "#03121A", 1400, 4.0)] if dark else \
        [("#79CBCC", "#5FB8BC", 1060, 0.0), ("#4FA9B0", "#3B929B", 1230, 2.1), ("#2C7F8A", "#1D6673", 1400, 4.0)]
    corals = [("#B4517A", "#7E3260"), ("#E0713A", "#A8451F"), ("#7A5BB5", "#4C3585")] if dark else \
        [("#FF9DB5", "#F0708F"), ("#FFB27A", "#F5821F"), ("#C3A5F5", "#9A77DE")]
    plants = [[(250, 1), (2230, 1.25)], [(620, 1.1), (1990, 0.9)], [(1050, 0.8), (2420, 1.15), (60, 1.0)]]
    for (top, bottom, base, phase), coral, places in zip(layers, corals, plants):
        line = wave(base, (55, 1700, phase), (22, 620, phase * 2))
        for x, k in places:
            foot = float(line(np.float32(x)))
            for lean, long in ((-34, 250), (-13, 370), (11, 330), (33, 230)):
                a, length = np.deg2rad(lean), long * k
                p.fill(box(x + np.sin(a) * length / 2, foot - np.cos(a) * length / 2 + 40, 78 * k, length + 80, 39 * k, lean), coral[0], coral[1], shadow=0.08)
        p.fill(below(line), top, bottom, shadow=0.14)
    bubbles(p, [(1380, 520, 54), (1470, 380, 30), (1330, 310, 20), (1760, 700, 26)], "#9FE0E0" if dark else "#FFFFFF", 0.5)
    return p


def waves(dark):
    p = Picture("#1D2A5C", "#101736") if dark else Picture("#FFE9D6", "#FFD0B0")
    p.fill(circle(1930, 470, 230), "#FFB000" if dark else "#FF9A3D", "#F5821F" if dark else "#FF7A3D", shadow=0.05)
    colors = [("#33489A", "#27397E"), ("#2A3D88", "#1F2F6B"), ("#213273", "#182658"), ("#192761", "#121C47"), ("#111B49", "#0B1230")] if dark else \
        [("#A9C4F7", "#8FB0F0"), ("#86A8EE", "#6D92E3"), ("#668BDD", "#4F75CC"), ("#4A6EC2", "#3859AB"), ("#34529C", "#233D80")]
    for i, (top, bottom) in enumerate(colors):
        p.fill(below(wave(640 + i * 205, (78 - i * 5, 1500 + i * 130, i * 1.7), (26, 640, i * 2.3))), top, bottom, shadow=0.16)
    return p


def bubbles_picture(dark):
    p = Picture("#46256B", "#150C2B") if dark else Picture("#F6E6FF", "#D9C4FA")
    p.glow(300, 200, 1500, "#8E4FC2" if dark else "#FFFFFF", 0.5)
    spots = [(1960, 980, 470, 0), (1180, 1370, 300, 1), (2330, 330, 240, 2), (1370, 610, 190, 0), (520, 1160, 215, 2), (820, 420, 120, 1), (1700, 230, 95, 1), (190, 520, 90, 0)]
    colors = [("#8A4FC4", "#532A86"), ("#C2527F", "#7E2C56"), ("#4C62C9", "#2B3A8C")] if dark else \
        [("#CDA9FA", "#A97BEB"), ("#FFB3CF", "#F58AB0"), ("#AFC1FF", "#8AA2F7")]
    for x, y, r, c in spots:
        p.fill(circle(x, y, r), *colors[c], shadow=0.14, angle=60)
        p.fill(ellipse(x - r * 0.42, y - r * 0.46, r * 0.26, r * 0.13, -42), "#FFFFFF", alpha=0.22 if dark else 0.55)
    return p


def shapes(dark):
    p = Picture("#2B2320", "#17110F") if dark else Picture("#FFF4E8", "#FFE3C7")
    c = [("#F5821F", "#C85A08"), ("#3A5491", "#1B2B4B"), ("#C78500", "#8F5C00"), ("#2F7D77", "#17504C"), ("#A6476B", "#6E2743")] if dark else \
        [("#FFA24D", "#F5821F"), ("#8FB0F0", "#5E86D6"), ("#FFCF57", "#FFB000"), ("#8AD6CC", "#55B5AA"), ("#FFB0C5", "#F284A3")]
    p.fill(cookie(1890, 560, 420, 9, 0.075, 10), *c[0], shadow=0.14)
    p.fill(box(1130, 1230, 900, 380, 190, -24), *c[1], shadow=0.14)
    p.fill(cookie(2230, 1270, 270, 4, 0.16, 45), *c[2], shadow=0.14)
    p.fill(cookie(470, 1330, 290, 12, 0.05), *c[3], shadow=0.14)
    p.fill(box(1190, 400, 330, 330, 110, 20), *c[4], shadow=0.14)
    p.fill(cookie(300, 520, 190, 6, 0.09, 12), *c[2], shadow=0.14)
    return p


def seabed(dark):
    p = Picture("#164A7A", "#071A33") if dark else Picture("#CBEBFF", "#7CC0EE")
    for x, w, tilt, a in ((520, 210, 17, 0.10), (980, 330, 14, 0.13), (1560, 180, 10, 0.10), (1960, 300, 6, 0.12)):
        ray = box(x, 500, w, 2600, 8, tilt)
        fade = np.clip(1.15 - Y / 1350, 0, 1)
        p.pixels += (rgb("#7FC4F5" if dark else "#FFFFFF") - p.pixels) * (np.clip(0.5 - ray / 60, 0, 1) * fade * a * (1 if dark else 3))[..., None]
    sand = [("#8A6A3F", "#6B4F2C"), ("#6E5230", "#523B20"), ("#4F3A20", "#352612")] if dark else [("#FFE7B8", "#FBD48F"), ("#FBD594", "#F2BE6B"), ("#F0BE70", "#E0A44B")]
    for i, (top, bottom) in enumerate(sand):
        p.fill(below(wave(1130 + i * 165, (70, 2300, i * 2.2 + 0.6), (18, 700, i))), top, bottom, shadow=0.12)
    star = polygon([(1990 + r * np.cos(np.deg2rad(a - 80)), 1425 + 0.8 * r * np.sin(np.deg2rad(a - 80)))
                    for a, r in [(i * 36, 118 if i % 2 == 0 else 52) for i in range(10)]])
    p.fill(star, "#F5821F", "#D9600C", shadow=0.12)
    bubbles(p, [(1750, 640, 44), (1830, 520, 26), (1700, 470, 18)], "#BFE4FF" if dark else "#FFFFFF", 0.5)
    return p


def lilies(dark):
    p = Picture("#123B33", "#071D1A") if dark else Picture("#CFEFD9", "#97D6B4")
    for x, y, r in ((1500, 760, 620), (1500, 760, 860), (1500, 760, 1120)):
        p.fill(np.abs(circle(x, y, r)) - 5, "#5FA58D" if dark else "#FFFFFF", alpha=0.18 if dark else 0.45)
    for x, y, r, turn, k in ((2060, 1130, 400, 200, 0), (520, 420, 330, 30, 1), (1180, 1330, 250, 285, 1), (2300, 360, 270, 120, 0), (230, 1240, 210, 340, 0)):
        c = [("#2F7D4F", "#1D5A3A"), ("#23694A", "#134533")][k] if dark else [("#7CC98A", "#4FA968"), ("#5DB588", "#38936B")][k]
        dx, dy = turned(x, y, turn)
        notch = (np.abs(dy) - dx * 0.30) * 0.95
        p.fill(np.maximum(circle(x, y, r), -notch), *c, shadow=0.16, angle=50)
        for i in range(1, 8):
            vein = box(x + np.cos(np.deg2rad(turn + i * 45)) * r * 0.42, y + np.sin(np.deg2rad(turn + i * 45)) * r * 0.42, r * 0.72, 5, 2, turn + i * 45)
            p.fill(vein, "#FFFFFF", alpha=0.10 if dark else 0.22)
    x, y = 1980, 1090
    for ring, long, wide, c in ((8, 190, 62, ("#C95F8A", "#93375F")), (8, 130, 50, ("#E58FB0", "#C95F8A"))) if dark else ((8, 190, 62, ("#FFC2D8", "#F58FB4")), (8, 130, 50, ("#FFE3EC", "#FFC2D8"))):
        for i in range(ring):
            a = i * 45 + (22.5 if long < 150 else 0)
            p.fill(ellipse(x + np.cos(np.deg2rad(a)) * long * 0.55, y + np.sin(np.deg2rad(a)) * long * 0.55, long * 0.62, wide, a), *c, shadow=0.05)
    p.fill(circle(x, y, 44), "#FFB000", "#F5821F")
    return p


def scales(dark):
    p = Picture("#3A1620", "#1A090E") if dark else Picture("#FFE1D6", "#FFC4AE")
    r = 235
    a, b, c = (rgb(t) for t in (("#7A2B1C", "#C9591A", "#4B1A2E") if dark else ("#FF9A6B", "#FFC670", "#F5837F")))
    for row in range(-1, 18):
        y = HEIGHT + r * 0.6 - row * r * 0.5
        for column in range(-1, 8):
            x = column * r * 1.72 + (r * 0.86 if row % 2 else 0)
            t, u = np.clip(x / WIDTH, 0, 1), np.clip(y / HEIGHT, 0, 1)
            color = (a * (1 - t) + b * t) * (0.45 + 0.55 * u) + c * (0.55 - 0.55 * u)
            top = "#" + "".join(f"{int(v * 255):02X}" for v in np.clip(color * 1.08, 0, 1))
            low = "#" + "".join(f"{int(v * 255):02X}" for v in np.clip(color * 0.88, 0, 1))
            p.fill(circle(x, HEIGHT - y, r), low, top, shadow=0.20)
    return p


COLLECTION = {"goldfish": goldfish, "reef": reef, "waves": waves, "bubbles": bubbles_picture, "shapes": shapes, "seabed": seabed, "lilies": lilies, "scales": scales}


def main():
    root = pathlib.Path(__file__).resolve().parent.parent
    arguments = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    arguments.add_argument("--out", type=pathlib.Path, default=root / "android/app/src/main/assets/wallpapers")
    arguments.add_argument("--only", choices=COLLECTION)
    options = arguments.parse_args()
    for name, draw in COLLECTION.items():
        if options.only in (None, name):
            for dark in (False, True):
                path = options.out / f"{name}{'-dark' if dark else ''}.webp"
                draw(dark).save(path)
                print(f"{path.name}: {path.stat().st_size // 1024} KiB")


if __name__ == "__main__":
    main()
