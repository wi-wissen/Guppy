#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The real school server of Goldfish OS (server/goldfish-server) for the tests of :server, without root:

    school_server.py GOLDFISH_OS DIRECTORY ADDRESS PAIRING_KEY SCHOOL_KEY_FILE NAME

It serves on port 47110 of ADDRESS (127.0.0.1, 127.0.0.2, …) with its state in DIRECTORY, prints one line of JSON
when it is ready and runs until its standard input ends. Replaced are only the paths, the commands of the system
(firewall, Samba, Avahi, containers) and the address; protocol, accounts and certificates are the original. The
settings are the files in DIRECTORY/config, the passwords DIRECTORY/shadow, the switches DIRECTORY/state/settings.json and change.json.

GUPPY_CACHE=files or internet: it is a cache for the apps of the tablets as well (goldfish_android_cache.py), with the
original nginx.conf in the nginx of this computer on port 47111. With "files" the internet is the directory
DIRECTORY/web, where the contents of an address lie under its SHA-256; with "internet" it is the internet, or whatever
https_proxy and SSL_CERT_FILE make of it. A line of JSON on the standard input is a request of the page "Tablets"
(goldfish_android.Admin); its answer is printed.
"""

import email.message
import errno
import faulthandler
import hashlib
import importlib.machinery
import importlib.util
import io
import json
import os
import pathlib
import socket
import subprocess
import sys
import threading
import time
import traceback
import urllib.response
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

ADMIN_PASSWORD, MAIN_PASSWORD = "example-admin 'ä'", "example-main 'ü'"
state, configuration = root / "state", root / "config"
# Several threads of the server change the umask of the whole process for a moment, and one can put back what another has
# set. A folder created with 0177 cannot be entered, and the cache then never starts. That is no matter for root, but it
# is here.
os.umask(0o022)
os.umask = lambda _mask: 0o022
for folder in (state, configuration, root / "run"):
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


def lock(key, password):
    """KEY encrypted with PASSWORD as goldfish_school_key does it, whose questions need the system."""
    path = root / "run/locking"
    path.write_text(key)
    path.chmod(0o600)
    subprocess.run(["ssh-keygen", "-q", "-p", "-P", "", "-N", password, "-a", "100", "-f", str(path)], check=True, stdout=subprocess.DEVNULL)
    locked = path.read_text()
    path.unlink()
    return locked


if school_key_file:
    # As it is stored on a school server.
    school_key = pathlib.Path(school_key_file).read_text()
    write(configuration / "classroom.json", {
        "version": 1, "school_public_key": " ".join(config.school_public_key(school_key).split()[:2]), "private_key": school_key,
        "locked_key": lock(school_key, ADMIN_PASSWORD)})
hashed = [subprocess.run(["openssl", "passwd", "-6", "-stdin"], input=password, capture_output=True, text=True,
                         check=True).stdout.strip() for password in (ADMIN_PASSWORD, MAIN_PASSWORD)]
(root / "shadow").write_text(f"admin:{hashed[0]}:1:0:99999:7:::\nroot:{hashed[1]}:1:0:99999:7:::\n", encoding="utf-8")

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

cache = os.environ.get("GUPPY_CACHE")
try:
    import goldfish_android as tablets
    import goldfish_android_cache as apps
except ImportError:  # an older goldfish-os
    tablets = apps = None
if apps:
    tablets.STORE, tablets.APPS = str(state / "android.json"), str(state / "android")
    apps.SOURCES = str(state / "android-sources.json")
if cache:
    caching, kept = service.gc, root / "cache"
    for key, value in {"CACHE_STATE": state / "cache", "CACHE_TLS": state / "tls", "CACHE_CERT": state / "tls/cache.crt",
                       "CACHE_KEY": state / "tls/cache.key", "CACHE_DATA": kept, "APPS_DATA": kept / "apps",
                       "IMAGE_DATA": kept / "image", "EXTRA_DATA": kept / "extra-data", "ANDROID_DATA": kept / "android",
                       "CACHE_STATUS": state / "cache-status.json", "CACHES_ON_SERVER": state / "caches.json"}.items():
        setattr(caching, key, str(value))
    caching.public_host = lambda _host: True  # the names of the test exist nowhere
    if cache == "files":
        def open_url(url, headers):
            path = root / "web" / hashlib.sha256(url.encode()).hexdigest()
            with open(root / "asked", "a", encoding="ascii") as asked:
                asked.write(url + "\n")
            if not path.exists():
                raise apps.Gone()
            data = path.read_bytes()
            etag = '"' + hashlib.sha256(data).hexdigest()[:16] + '"'
            if headers.get("If-None-Match") == etag:
                return None
            answer = email.message.Message()
            answer["ETag"], status = etag, 200
            part = tablets.byte_range(headers.get("Range"), len(data))
            if part:
                answer["Content-Range"], status = f"bytes {part[0]}-{part[1]}/{len(data)}", 206
                data = data[part[0]:part[1] + 1]
            answer["Content-Length"] = str(len(data))
            return urllib.response.addinfourl(io.BytesIO(data), answer, url, status)
        apps.open_url = open_url

    def start_cache(_log):
        """gc.start without systemd and containers."""
        caching.ensure_cache_certificate()
        with mock.patch.object(caching.os, "chown"):
            caching.write_configs(str(goldfish / "server/cache"))
        text = (state / "cache/nginx.conf").read_text()
        for old, new in (("/tmp/", f"{root}/"), ("/var/cache/nginx/", f"{kept}/"), ("/tls/", f"{state}/tls/"),
                         ("user nginx;", "user root;" if os.geteuid() == 0 else ""),
                         ("access_log /dev/stdout", f"access_log {root}/access.log"), ("error_log stderr", f"error_log {root}/error.log")):
            text = text.replace(old, new)
        (root / "nginx.conf").write_text(text)
        global nginx
        nginx = subprocess.Popen(["nginx", "-c", str(root / "nginx.conf")], stdin=subprocess.DEVNULL, stdout=sys.stderr)
    caching.start = start_cache
    device = json.loads((configuration / "device.json").read_text())
    (configuration / "device.json").write_text(json.dumps({**device, "cache": True}))
nginx = None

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
    while cache:  # nginx, and the answers behind it
        try:
            gs.fetch_certificate(address, port=47111, timeout=5)
            socket.create_connection(("127.0.0.1", apps.PORT), 5).close()
            break
        except (gs.ServerError, OSError) as error:
            if nginx and nginx.poll() is not None:  # for example another program has the port
                log = root / "error.log"
                sys.exit("nginx has ended:\n" + (log.read_text()[-1500:] if log.exists() else ""))
            if time.monotonic() > end:
                sys.exit(f"The cache does not answer: {error}")
            time.sleep(0.1)
faulthandler.cancel_dump_traceback_later()
fingerprint = (state / "fingerprint").read_text().strip()
print(json.dumps({"fingerprint": fingerprint, "code": gs.short_code(fingerprint), "admin_password": ADMIN_PASSWORD,
                  "main_password": MAIN_PASSWORD, "people": people}), flush=True)
page = tablets.Admin() if tablets else None
for line in sys.stdin:
    print(json.dumps(page.answer(json.loads(line))), flush=True)
if nginx:
    nginx.terminate()
    nginx.wait(10)
os._exit(0)
