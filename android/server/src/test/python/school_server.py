#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The real school server of Goldfish OS (server/goldfish-server) for the tests of :server, without root:

    school_server.py GOLDFISH_OS DIRECTORY ADDRESS PAIRING_KEY SCHOOL_KEY_FILE NAME

It serves on port 47110 of ADDRESS (127.0.0.1, 127.0.0.2, …) with its state in DIRECTORY, prints one line of JSON
when it is ready and runs until its standard input ends. Replaced are only the paths, the commands of the system
(firewall, Samba, Avahi, containers) and the address; protocol, accounts and certificates are the original. The
settings are the files in DIRECTORY/config, the switches DIRECTORY/state/settings.json and change.json.
"""

import errno
import faulthandler
import importlib.machinery
import importlib.util
import json
import os
import pathlib
import subprocess
import sys
import threading
import time
import traceback
from unittest import mock

goldfish, directory, address, pairing_key, school_key_file, name = sys.argv[1:]
goldfish, root = pathlib.Path(goldfish).resolve(), pathlib.Path(directory).resolve()
sys.dont_write_bytecode = True
sys.path[:0] = [str(goldfish / part) for part in ("server", "classroom", "system/usr/lib/goldfish")]

import goldfish_accounts as ga  # noqa: E402
import goldfish_classroom as gc  # noqa: E402
import goldfish_config as config  # noqa: E402
import goldfish_server as gs  # noqa: E402
import goldfish_server_accounts as gsa  # noqa: E402
import goldfish_server_classroom as gsc  # noqa: E402
import goldfish_update as gu  # noqa: E402

ADMIN_PASSWORD = "example-admin 'ä'"
state, configuration = root / "state", root / "config"
# "avahi" too: the server would create it itself, but another of its threads sets the umask of the whole process to 0177
# for a moment. A folder created just then cannot be entered. That is no matter for root, but it is here.
for folder in (state, configuration, root / "run", root / "avahi"):
    folder.mkdir(parents=True, exist_ok=True)

for key, value in {
    "STATE_DIR": state, "TLS_DIR": state / "tls", "CERT": state / "tls/server.crt", "KEY": state / "tls/server.key",
    "FINGERPRINT_FILE": state / "fingerprint", "DEVICES": state / "devices.json", "RUN_DIR": root / "run",
    "APP_LINK": root / "run/app", "AVAHI_SERVICE": root / "avahi/goldfish-server.service",
    "SERVER_SETTINGS": state / "settings.json", "CHANGE": state / "change.json", "SHADOW": root / "shadow",
    "GRUB_USER_CFG": root / "user.cfg", "WIFI_CONNECTION": root / "wifi", "WIFI_RUNTIME": root / "wifi",
}.items():
    setattr(gs, key, str(value))
gu.SERVER_SETTINGS = str(state / "settings.json")
config.CONFIG_DIR = str(configuration)
gc.CONFIG = str(configuration / "classroom.json")
gsc.WORK_DIR = str(root / "run")

room, number = name.split("-")


def write(path, data):
    if not path.exists():
        path.write_text(json.dumps(data), encoding="utf-8")


write(configuration / "device.json", {"version": 1, "room": room, "number": number, "server": True})
if pairing_key:
    write(configuration / "server.json", {"version": 1, "key": pairing_key, "server": name})
if school_key_file:
    write(configuration / "classroom.json", {"version": 1, "private_key": pathlib.Path(school_key_file).read_text()})
hashed = subprocess.run(["openssl", "passwd", "-6", "-stdin"], input=ADMIN_PASSWORD, capture_output=True, text=True,
                        check=True).stdout.strip()
(root / "shadow").write_text(f"admin:{hashed}:1:0:99999:7:::\n", encoding="utf-8")

loader = importlib.machinery.SourceFileLoader("goldfish_server_service", str(goldfish / "server/goldfish-server"))
spec = importlib.util.spec_from_loader(loader.name, loader)
service = importlib.util.module_from_spec(spec)
loader.exec_module(service)
service.SHADOW = str(root / "shadow")
service.gc.stop = lambda *_: None          # the cache's containers
gsa.samba_port = lambda *_: None           # the firewall
gsa.ADMIN_SOCKET = str(root / "run/admin.sock")
ga.WORDS = str(goldfish / "server/words/nouns-de.txt")
ga.AUDIT_LOG, ga.USAGE = str(root / "audit.log"), str(root / "usage.json")
ga.Store.ensure_folders = lambda _: None
ga.STATE_DIR = str(state)

original = config.load_applied
config.load_applied = lambda topic, directory=str(configuration): original(topic, directory)

accounts = gsa.AccountService(str(state / "accounts.json"), str(root / "data"), str(state / "sessions.json"), samba=False)
people = {}
if not accounts.store.accounts():
    group = accounts.store.new_group("7a", "class")
    for first, last, role, password in (("Dora", "Lehmann", "teacher", "example-dora 1"), ("Ben", "Öztürk", "pupil", "example-ben 1"),
                                        ("Mia", "Neu", "pupil", None)):
        account = accounts.store.new_account(first, last, role, [group["id"]])
        if password:
            accounts.store.set_password(account, password)
        else:
            password = accounts.store.reset_password(account)
        people[first.lower()] = {"username": account["username"], "password": password}
    accounts.store.save()
gsa.AccountService = lambda: accounts


class OneAddress(service.Server4):
    def __init__(self, _any, handler):
        super().__init__((address, gs.PORT), handler)


def no_ipv6(*_):
    raise OSError(errno.EAFNOSUPPORT, "one IPv4 address only")


service.Server, service.Server4 = no_ipv6, OneAddress
service.log = gsa.log = gsc.log = lambda text: print(text, file=sys.stderr, flush=True)
socket_name = mock.patch.object(service.socket, "gethostname", lambda: name)
socket_name.start()


def serve():
    try:
        service.serve()
    except BaseException:  # noqa: BLE001 - the port stays open without anybody behind it, so the end must be loud
        traceback.print_exc()
        os._exit(1)


# The server listens before it answers: one connection that waits. If it takes long, server.log says where it hangs.
faulthandler.dump_traceback_later(10, repeat=True)
with mock.patch.object(service.signal, "signal"):
    threading.Thread(target=serve, daemon=True).start()
    end = time.monotonic() + 120
    while True:
        try:
            gs.fetch_certificate(address, timeout=60)
            break
        except gs.ServerError as error:
            if time.monotonic() > end:
                sys.exit(f"The server does not answer: {error}")
            time.sleep(0.1)
faulthandler.cancel_dump_traceback_later()
fingerprint = (state / "fingerprint").read_text().strip()
print(json.dumps({"fingerprint": fingerprint, "code": gs.short_code(fingerprint), "admin_password": ADMIN_PASSWORD,
                  "people": people}), flush=True)
sys.stdin.read()
os._exit(0)
