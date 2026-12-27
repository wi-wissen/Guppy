#!/usr/bin/python3 -I
# SPDX-License-Identifier: GPL-3.0-or-later
"""Test only: the desktop of the pupil device of device.sh. It stands in for goldfish-classroom-capture (no argument)
and goldfish-classroom-viewer (fullscreen or window), which need GNOME. Started by the real goldfish-classroomd in the
same way, and it speaks with the real goldfish_rfb.py.

The screen has four colours, and a white square where the mouse was pressed last. What arrives is written down in
/run/goldfish-test: input.jsonl (keys and pointer), shown.json (the newest picture of the teacher)."""

import io
import json
import os
import select
import socket
import sys

sys.path.insert(0, "/usr/lib/goldfish")
import goldfish_classroom as gc  # noqa: E402
import goldfish_rfb as rfb  # noqa: E402
from PIL import Image, ImageDraw  # noqa: E402

FOLDER = "/run/goldfish-test"
SIZE = 1280, 800
COLOURS = [(200, 40, 40), (40, 160, 60), (40, 60, 200), (220, 180, 40)]  # top left, top right, bottom left, bottom right


def note(kind, *event):
    with open(FOLDER + "/input.jsonl", "a", encoding="utf-8") as f:
        f.write(json.dumps([kind, *event]) + "\n")


class Screen:
    def __init__(self):
        self.image = Image.new("RGB", SIZE)
        draw = ImageDraw.Draw(self.image)
        w, h = SIZE[0] // 2, SIZE[1] // 2
        for i, colour in enumerate(COLOURS):
            draw.rectangle([i % 2 * w, i // 2 * h, i % 2 * w + w, i // 2 * h + h], fill=colour)

    def press(self, x, y):
        ImageDraw.Draw(self.image).rectangle([x - 60, y - 60, x + 60, y + 60], fill=(255, 255, 255))

    def raw(self):
        return self.image.tobytes("raw", "BGRX"), *SIZE

    def thumb(self):
        out = io.BytesIO()
        self.image.resize((480, 300)).save(out, "WEBP", quality=70)
        return out.getvalue()


class View:
    def __init__(self, capture, sock, mode, rest):
        self.capture, self.sock, self.mode, self.out, self.mask = capture, sock, mode, bytearray(), 0
        self.server = rfb.Server(self.out.extend, name="r900-07")
        self.server.on_key = self.on_key
        self.server.on_pointer = self.on_pointer
        self.server.set_frame(*capture.screen.raw())
        self.server.feed(rest)

    @property
    def controls(self):
        return self.mode == "control" and not self.capture.locked

    def on_key(self, down, keysym, _keycode):
        note("key" if self.controls else "dropped", down, keysym)

    def on_pointer(self, mask, x, y):
        note("pointer" if self.controls else "dropped", mask, x, y)
        if self.controls and mask & 1 and not self.mask & 1:
            self.capture.pressed(x, y)
        self.mask = mask


class Capture:
    def __init__(self, sock):
        self.sock, self.reader, self.screen = sock, gc.Reader(), Screen()
        self.views, self.fds, self.locked = [], [], False
        self.send({"type": "picture", "state": "ok"})
        self.send({"type": "frame", "kind": "thumb"}, self.screen.thumb())

    def send(self, header, payload=None):
        self.sock.sendall(gc.encode(header, payload))

    def report(self):
        self.send({"type": "views", "count": len(self.views), "control": any(view.controls for view in self.views)})

    def pressed(self, x, y):
        self.screen.press(x, y)
        for view in self.views:
            view.server.set_frame(*self.screen.raw())
        self.send({"type": "frame", "kind": "thumb"}, self.screen.thumb())

    def command(self):
        data, fds, _flags, _address = socket.recv_fds(self.sock, 65536, 8)
        self.fds += fds
        if not data:
            sys.exit()
        for header, payload in self.reader.feed(data):
            if header.get("cmd") == "view" and self.fds:
                self.views.append(View(self, socket.socket(fileno=self.fds.pop(0)), header["mode"], payload or b""))
            elif header.get("cmd") == "locked":
                self.locked = bool(header["on"])
                # As the real one: "no large view" before the first one is there would end it at once.
                if not self.views:
                    continue
            self.report()

    def run(self):
        while True:
            for view in self.views:
                if not view.out:
                    view.server.pump()
            ready, writable, _ = select.select([self.sock, *(view.sock for view in self.views)],
                                               [view.sock for view in self.views if view.out], [], 0.05)
            for view in list(self.views):
                try:
                    if view.sock in writable:
                        del view.out[:view.sock.send(view.out)]
                    if view.sock in ready:
                        data = view.sock.recv(65536)
                        if not data:
                            raise OSError("closed")
                        view.server.feed(data)
                except (OSError, rfb.ProtocolError):
                    view.sock.close()
                    self.views.remove(view)
                    self.report()
            if self.sock in ready:
                self.command()


def decode(data):
    image = Image.open(io.BytesIO(data)).convert("RGB")
    return image.tobytes(), *image.size


def show(sock, mode):
    pictures = 0

    def on_update():
        nonlocal pictures
        pictures += 1
        # In the order of the framebuffer: BGRx. Places in eighths of the picture.
        at = {f"{x},{y}": client.framebuffer[(client.height * y // 8 * client.width + client.width * x // 8) * 4:][:3][::-1]
              for x in (1, 4, 7) for y in (1, 4, 7)}
        with open(FOLDER + "/shown.new", "w", encoding="utf-8") as f:
            json.dump({"mode": mode, "pictures": pictures, "width": client.width, "height": client.height,
                       "at": {place: list(colour) for place, colour in at.items()}}, f)
        os.rename(FOLDER + "/shown.new", FOLDER + "/shown.json")

    client = rfb.Client(sock.sendall, decode, on_update=on_update)
    client.feed(bytes.fromhex(os.environ["GOLDFISH_CLASSROOM_REST"]))
    while data := sock.recv(1 << 20):
        client.feed(data)


connection = socket.socket(fileno=int(os.environ["GOLDFISH_CLASSROOM_FD"]))
if sys.argv[1:]:
    show(connection, sys.argv[1])
else:
    Capture(connection).run()
