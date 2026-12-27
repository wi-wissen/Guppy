"""A WebDAV server with the drive of one person, for the emulator tests. netdrives.json must name dav://10.0.2.2:8765/."""
import base64
import email.utils
import hashlib
import http.server
import pathlib
import shutil
import socket
import sys
import tempfile
import threading
import time
import urllib.parse

PORT = 8765
USER, PASSWORD = "mia", "drive-password"
ROOT = pathlib.Path(tempfile.mkdtemp(prefix="guppy-dav-"))
away = False        # connections break while a file is sent
slow = 0            # seconds until a file is taken


class Dav(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def path_of(self, address):
        names = [n for n in urllib.parse.unquote(urllib.parse.urlsplit(address).path).split("/") if n]
        assert ".." not in names
        return ROOT.joinpath(*names)

    def answer(self, code, body=b"", **headers):
        self.send_response(code)
        for name, value in headers.items():
            self.send_header(name.replace("_", "-"), value)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def tag(self, path):
        return '"' + hashlib.sha256(path.read_bytes()).hexdigest()[:16] + '"'

    def handle_one(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        wanted = "Basic " + base64.b64encode(f"{USER}:{PASSWORD}".encode()).decode()
        if self.headers.get("Authorization") != wanted:
            return self.answer(401, WWW_Authenticate='Basic realm="e2e"')
        path = self.path_of(self.path)
        if self.command == "PUT" and away:
            self.close_connection = True
            return self.connection.shutdown(socket.SHUT_RDWR)
        if self.command == "PUT":
            time.sleep(slow)
            if self.headers.get("If-None-Match") == "*" and path.exists():
                return self.answer(412)
            match = self.headers.get("If-Match")
            if match and (not path.exists() or match != self.tag(path)):
                return self.answer(412)
            path.write_bytes(body)
            return self.answer(201)
        if self.command == "MKCOL":
            path.mkdir()
            return self.answer(201)
        if not path.exists():
            return self.answer(404)
        if self.command == "PROPFIND":
            shown = [path] + (sorted(path.iterdir()) if path.is_dir() and self.headers.get("Depth") == "1" else [])
            return self.answer(207, ('<?xml version="1.0"?><multistatus xmlns="DAV:">' + "".join(map(self.entry, shown)) + "</multistatus>").encode(),
                               Content_Type="application/xml")
        if self.command == "GET":
            data, start = path.read_bytes(), 0
            wanted_range = self.headers.get("Range", "")
            if wanted_range.startswith("bytes="):
                start = int(wanted_range[6:].split("-")[0])
                return self.answer(206, data[start:], Content_Range=f"bytes {start}-{len(data) - 1}/{len(data)}", ETag=self.tag(path))
            return self.answer(200, data, ETag=self.tag(path))
        if self.command == "DELETE":
            shutil.rmtree(path) if path.is_dir() else path.unlink()
            return self.answer(204)
        if self.command == "MOVE":
            path.rename(self.path_of(self.headers["Destination"]))
            return self.answer(201)
        return self.answer(405)

    do_GET = do_PUT = do_PROPFIND = do_MKCOL = do_DELETE = do_MOVE = handle_one

    def entry(self, path):
        href = "/" + urllib.parse.quote(str(path.relative_to(ROOT)).removeprefix("."))
        date = email.utils.formatdate(path.stat().st_mtime, usegmt=True)
        kind = "<resourcetype><collection/></resourcetype>" if path.is_dir() else \
            f"<resourcetype/><getcontentlength>{path.stat().st_size}</getcontentlength><getetag>{self.tag(path)}</getetag>"
        return (f"<response><href>{href}</href><propstat><prop>{kind}<getlastmodified>{date}</getlastmodified></prop>"
                "<status>HTTP/1.1 200 OK</status></propstat></response>")


class Server(http.server.ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        """A slow drive answers when the tablet has long given up. Anything else is a fault of the test."""
        if not isinstance(sys.exc_info()[1], ConnectionError):
            super().handle_error(request, client_address)


def start():
    threading.Thread(target=Server(("0.0.0.0", PORT), Dav).serve_forever, daemon=True).start()
