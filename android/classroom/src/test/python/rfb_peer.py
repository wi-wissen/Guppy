# SPDX-License-Identifier: GPL-3.0-or-later
"""Test only: goldfish_rfb.py and goldfish_classroom_show.py of Goldfish OS as the other end of an RFB connection on
stdin and stdout.

    rfb_peer.py CLASSROOM-DIR server SCENES [jpeg]   the pupil side of Goldfish OS, showing the pictures of SCENES
    rfb_peer.py CLASSROOM-DIR show SCENES [jpeg]     the teacher PC showing its screen
    rfb_peer.py CLASSROOM-DIR client OUT COUNT       the app or the viewer of Goldfish OS; writes each picture to OUT
                                                     and the keys and pointers of OUT/input.json are sent first
SCENES holds N.raw: width, height (little endian, 32 bits), then BGRx."""

import io
import json
import os
import select
import struct
import sys
import types

sys.path.insert(0, sys.argv[1])
try:
    from gi.repository import GLib  # noqa: F401
except ImportError:      # goldfish_classroom_show uses it for its sockets only, which are not tested here
    sys.modules["gi"] = types.ModuleType("gi")
    sys.modules["gi.repository"] = types.ModuleType("gi.repository")
    sys.modules["gi.repository"].GLib = None
import goldfish_rfb as rfb  # noqa: E402


def write(data):
    view = memoryview(data)
    while view:
        view = view[os.write(1, view):]


def jpeg_encode(rgb, width, height, quality):
    from PIL import Image
    out = io.BytesIO()
    Image.frombytes("RGB", (width, height), bytes(rgb)).save(out, "JPEG", quality=quality)
    return out.getvalue()


def jpeg_decode(data):
    from PIL import Image
    image = Image.open(io.BytesIO(data)).convert("RGB")
    return image.tobytes(), *image.size


def scenes(path):
    for number in range(len([n for n in os.listdir(path) if n.endswith(".raw")])):
        with open(os.path.join(path, f"{number}.raw"), "rb") as f:
            width, height = struct.unpack("<II", f.read(8))
            yield f.read(), width, height


def serve(path, jpeg, show):
    pictures = list(scenes(path))
    if show:
        import goldfish_classroom_show as module
        module.UPDATES_PER_SECOND, module.BYTES_PER_SECOND = 1000, 10 ** 9
        broadcast = module.Broadcast(jpeg)
        peer = module.Viewer(write, "r204-lehrer")
        broadcast.add(peer)
        put, pump = broadcast.set_frame, broadcast.pump
    else:
        budget = rfb.Budget(rate=10 ** 9)
        peer = rfb.Server(write, name="r204-07", jpeg=jpeg, budget=budget)
        put, pump = peer.set_frame, peer.pump
    events = []
    peer.on_key = lambda *event: events.append(["key", *event])
    peer.on_pointer = lambda *event: events.append(["pointer", *event])
    put(*pictures.pop(0))
    while True:
        if select.select([0], [], [], 0.01)[0]:
            data = os.read(0, 65536)
            if not data:
                break
            peer.feed(data)
            if show:
                peer.idle = True
        pump()
        # The next picture once this one is out and the client asks again.
        out = peer.dirty == set() if show else peer.sent_serial == peer.frame_serial
        if pictures and out and peer.request is not None:
            put(*pictures.pop(0))
    with open(os.path.join(path, "events.json"), "w", encoding="utf-8") as f:
        json.dump(events, f)


def view(out, count):
    done = []

    def on_update():
        with open(os.path.join(out, f"{len(done)}.raw.new"), "wb") as f:
            f.write(struct.pack("<II", client.width, client.height) + bytes(client.framebuffer))
        os.rename(os.path.join(out, f"{len(done)}.raw.new"), os.path.join(out, f"{len(done)}.raw"))
        if not done:
            with open(os.path.join(out, "input.json"), encoding="utf-8") as f:
                for kind, *args in json.load(f):
                    getattr(client, kind)(*args)
        done.append(1)

    client = rfb.Client(write, jpeg_decode, on_update=on_update)
    while len(done) < count:
        data = os.read(0, 1 << 20)
        if not data:
            break
        client.feed(data)


if __name__ == "__main__":
    if sys.argv[2] == "client":
        view(sys.argv[3], int(sys.argv[4]))
    else:
        serve(sys.argv[3], jpeg_encode if sys.argv[4:] == ["jpeg"] else None, sys.argv[2] == "show")
