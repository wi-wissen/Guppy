# SPDX-License-Identifier: GPL-3.0-or-later
"""Test only: the school server of Goldfish OS (server/goldfish-server) on port 47110 with its files in a folder of the
test, as server/tests/test_server.py runs it, with accounts and without Samba.

    server_peer.py CLASSROOM-DIR FOLDER SCHOOL-KEY PAIRING-KEY

Prints one line of JSON (the first passwords of the accounts) once it answers. Then one JSON object a line on stdin
changes something, answered with "ok"."""

import importlib.machinery
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import threading
import time
from unittest import mock

classroom, folder, school_key, pairing_key = sys.argv[1:5]
repo = os.path.dirname(classroom)
sys.dont_write_bytecode = True
sys.path[:0] = [os.path.join(repo, "server"), classroom, os.path.join(repo, "system/usr/lib/goldfish")]
out = os.dup(1)
os.dup2(2, 1)       # what the server logs is not for the test
import goldfish_accounts as ga  # noqa: E402
import goldfish_config as config  # noqa: E402
import goldfish_server as gs  # noqa: E402
import goldfish_server_accounts as gsa  # noqa: E402
import goldfish_server_classroom as gsc  # noqa: E402


def at(*parts):
    return os.path.join(folder, *parts)


state = at("server")
for name, value in {"STATE_DIR": state, "TLS_DIR": state + "/tls", "CERT": state + "/tls/server.crt",
                    "KEY": state + "/tls/server.key", "FINGERPRINT_FILE": state + "/fingerprint",
                    "DEVICES": state + "/devices.json", "RUN_DIR": at("run"), "APP_LINK": at("run/app"),
                    "AVAHI_SERVICE": at("avahi/server.service"), "SERVER_SETTINGS": state + "/settings.json",
                    "CHANGE": state + "/change.json", "SHADOW": at("shadow"), "GRUB_USER_CFG": at("user.cfg"),
                    "WIFI_CONNECTION": at("wifi.nmconnection"), "WIFI_RUNTIME": at("wifi2.nmconnection")}.items():
    setattr(gs, name, value)
hashed = subprocess.run(["openssl", "passwd", "-6", "geheim"], capture_output=True, text=True, check=True).stdout.strip()
with open(at("shadow"), "w", encoding="ascii") as f:
    f.write(f"root:!:1::::::\nadmin:{hashed}:1:0:99999:7:::\n")
os.makedirs(at("config"))
config.CONFIG_DIR = at("config")
with open(school_key, encoding="ascii") as f:
    school = f.read()


def write(topic, data):
    config.write_file(at("config", f"{topic}.json"), data, 0o600)


write("device", {"version": 1, "room": "r12", "number": "01"})
write("server", {"version": 1, "key": pairing_key, "server": "r12-01"})
write("classroom", {"version": 1, "private_key": school})

loader = importlib.machinery.SourceFileLoader("goldfish_server_main", os.path.join(repo, "server", "goldfish-server"))
main = importlib.util.module_from_spec(importlib.util.spec_from_loader(loader.name, loader))
loader.exec_module(main)
main.SHADOW = at("shadow")
load = config.load_applied
main.config = mock.Mock(wraps=config)
main.config.load_applied = lambda topic, _dir=None: load(topic, at("config"))
main.config.device_room = lambda: "r12"
main.config.effective_roles = config.effective_roles
main.config.CONFIG_DIR = at("config")
gsc.WORK_DIR, gsc.school_key = at("work"), lambda: school
ga.AUDIT_LOG, ga.USAGE = at("audit.log"), at("usage.json")
ga.WORDS = os.path.join(repo, "server/words/de.txt") if os.path.exists(os.path.join(repo, "server/words/de.txt")) \
    else next(os.path.join(r, n) for r, _d, names in os.walk(os.path.join(repo, "server/words")) for n in names)
ga.Store.ensure_folders = lambda _self: None
accounts = gsa.AccountService(at("accounts.json"), at("data"), at("sessions.json"), samba=False)
group = accounts.store.new_group("7a", "class")
people = [accounts.store.new_account(first, "Beispiel", role, [group["id"]])
          for first, role in (("Paula", "pupil"), ("Konrad", "teacher"))]
accounts.store.save()
accounts.start = lambda: None
gsa.AccountService, gsa.samba_port = lambda: accounts, lambda *_a: None

with mock.patch.object(main.signal, "signal"):
    threading.Thread(target=main.serve, daemon=True).start()
    for _ in range(200):
        try:
            gs.fetch_certificate("127.0.0.1", timeout=1)
            break
        except gs.ServerError:
            time.sleep(0.05)


def answer(data):
    os.write(out, json.dumps(data).encode() + b"\n")


with open(gs.FINGERPRINT_FILE, encoding="ascii") as f:
    fingerprint = f.read().strip()
answer({"fingerprint": fingerprint, "code": gs.short_code(fingerprint),
        "passwords": {a["username"]: a["first_password"] for a in people}})
for line in sys.stdin:
    command = json.loads(line)
    for topic, data in command.get("settings", {}).items():
        write(topic, data)
    if "distribute" in command:
        with open(gs.SERVER_SETTINGS, "w", encoding="utf-8") as f:
            json.dump({"distribute": command["distribute"]}, f)
    if "change" in command:
        with open(gs.CHANGE, "w", encoding="utf-8") as f:
            json.dump(command["change"], f)
    if "wallpaper" in command:
        shutil.copyfile(command["wallpaper"], at("config/wallpaper.jpg"))
    devices = {}
    if os.path.exists(gs.DEVICES):
        with open(gs.DEVICES, encoding="utf-8") as f:
            devices = json.load(f)
    answer({"devices": {key: value.get("inventory", {}) for key, value in devices.items()}})
