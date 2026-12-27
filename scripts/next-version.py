#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes the update for the emulator tests out of the app: the same APK with a higher version code.

    next-version.py APP.apk UPDATE.apk VERSION-CODE

Building the app a second time only for that takes as long as shrinking it again. Here the number is changed in the
binary manifest, everything else is copied, and the result is signed with the debug key of this computer, as the build
type "e2e" is. In the end the new file is compared with the old one: only the manifest may differ, and there only the
version code. The name of the version stays. Never for a release.

Needs the Android build tools (ANDROID_HOME) and the key Gradle made, ~/.android/debug.keystore (or GUPPY_DEBUG_KEYSTORE).
"""
import os
import pathlib
import re
import struct
import subprocess
import sys
import tempfile
import zipfile

VERSION_CODE = 0x0101021b  # android.R.attr.versionCode
STRINGS, RESOURCES, ELEMENT = 0x0001, 0x0180, 0x0102
INTEGERS = (0x10, 0x11)  # decimal, hexadecimal
# The signature before; apksigner writes a new one.
SIGNATURE = re.compile(r"META-INF/(MANIFEST\.MF|[^/]*\.(SF|RSA|DSA|EC))$")


def with_version(manifest, code):
    """The binary manifest [manifest] with the version code [code]."""
    data = bytearray(manifest)
    kind, header, size = struct.unpack_from("<HHI", data)
    if kind != 0x0003 or size != len(data):
        raise ValueError("not a binary manifest")
    at, resources = header, []
    while at < size:
        kind, header, length = struct.unpack_from("<HHI", data, at)
        if kind == RESOURCES:
            resources = struct.unpack_from(f"<{(length - header) // 4}I", data, at + header)
        if kind == ELEMENT:  # the first is <manifest>
            start, width, count = struct.unpack_from("<HHH", data, at + header + 8)
            for number in range(count):
                attribute = at + header + start + number * width
                name = struct.unpack_from("<I", data, attribute + 4)[0]
                if name < len(resources) and resources[name] == VERSION_CODE:
                    if data[attribute + 15] not in INTEGERS:
                        raise ValueError("the version code is not a number")
                    struct.pack_into("<I", data, attribute + 16, code)
                    return bytes(data)
            break
        at += length
    raise ValueError("no version code in the manifest")


def contents(path):
    with zipfile.ZipFile(path) as apk:
        return {it.filename: (it.compress_type, apk.read(it)) for it in apk.infolist() if not SIGNATURE.search(it.filename)}


def main():
    source, target, code = sys.argv[1], sys.argv[2], int(sys.argv[3])
    versions = pathlib.Path(os.environ["ANDROID_HOME"], "build-tools").glob("[0-9]*")
    tools = max((it for it in versions if "-" not in it.name), key=lambda it: [int(part) for part in it.name.split(".")])
    key = os.environ.get("GUPPY_DEBUG_KEYSTORE") or os.path.expanduser("~/.android/debug.keystore")

    def tool(name, *args):
        return subprocess.run([tools / name, *args], check=True, stdout=subprocess.PIPE, text=True).stdout

    with tempfile.TemporaryDirectory() as folder:
        changed, aligned = f"{folder}/changed.apk", f"{folder}/aligned.apk"
        with zipfile.ZipFile(source) as old, zipfile.ZipFile(changed, "w") as new:
            for entry in old.infolist():
                if not SIGNATURE.search(entry.filename):
                    data = old.read(entry)
                    copy = zipfile.ZipInfo(entry.filename, entry.date_time)
                    copy.compress_type = entry.compress_type
                    new.writestr(copy, with_version(data, code) if entry.filename == "AndroidManifest.xml" else data)
        tool("zipalign", "-P", "16", "-f", "4", changed, aligned)
        tool("apksigner", "sign", "--ks", key, "--ks-pass", "pass:android", "--ks-key-alias", "androiddebugkey",
             "--v4-signing-enabled", "false", "--out", target, aligned)

    before, after = contents(source), contents(target)
    manifest = before.pop("AndroidManifest.xml"), after.pop("AndroidManifest.xml")
    if before != after:
        sys.exit("something besides the manifest has changed")
    if manifest[1][1] != with_version(manifest[0][1], code):
        sys.exit("the manifest is not the one with the new number")

    def said(path):
        return tool("aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", path).splitlines()
    differences = [(a.strip(), b.strip()) for a, b in zip(said(source), said(target), strict=True) if a != b]
    if len(differences) != 1 or "versionCode" not in differences[0][1] or not differences[0][1].endswith(f"={code}"):
        sys.exit(f"the manifests differ in more than the version code: {differences}")

    def signer(path):
        return re.findall(r"certificate SHA-256 digest: (\w+)", tool("apksigner", "verify", "--print-certs", path))
    if not signer(source) or signer(source) != signer(target):
        sys.exit("the signatures are from different keys")
    tool("zipalign", "-c", "-P", "16", "4", target)
    print(f"{target}: {differences[0][0]} -> {differences[0][1]}, {len(before)} other files the same, same key")


if __name__ == "__main__":
    main()
