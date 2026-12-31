# SPDX-License-Identifier: GPL-3.0-or-later
"""Test only: runs goldfish-classroom-link, the root helper of the app Klassenraum, with its files in a folder of the
test instead of /run and /var/lib, and without root.

    link_peer.py CLASSROOM-DIR FOLDER

FOLDER holds key and known_hosts: a fixed teacher PC with the school's key. With teacher-key and teacher-key-cert.pub it
is a device on which somebody holds the teacher permission of a school server."""

import os
import runpy
import sys

classroom, folder = sys.argv[1:3]
sys.path.insert(0, classroom)
import goldfish_classroom as gc  # noqa: E402
import goldfish_classroom_layout as layout  # noqa: E402
import goldfish_classroom_webfilter as webfilter  # noqa: E402
import goldfish_classroom_wol as wol  # noqa: E402


def at(name):
    return os.path.join(folder, name)


gc.KEY, gc.KNOWN_HOSTS, gc.TEACHER_MARK = at("key"), at("known_hosts"), at("teacher")
gc.TEACHER_KEY, gc.TEACHER_CERT = at("teacher-key"), at("teacher-key-cert.pub")
if not os.path.exists(gc.TEACHER_CERT):
    open(gc.TEACHER_MARK, "a").close()
gc.show_socket = lambda _runtime: at("show.sock")
webfilter.load.__defaults__ = webfilter.save.__defaults__ = (at("webfilter.json"),)
wol.Known.__init__.__defaults__ = (at("devices.json"),)
layout.Store.__init__.__defaults__ = tuple(at("layouts.json") if isinstance(d, str) else d
                                           for d in layout.Store.__init__.__defaults__ or ())
os.geteuid = lambda: 0
sys.argv = ["goldfish-classroom-link"]
runpy.run_path(os.path.join(classroom, "goldfish-classroom-link"), run_name="__main__")
