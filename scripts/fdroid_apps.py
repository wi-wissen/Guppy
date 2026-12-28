#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes the list in which the website and the school server search for apps of F-Droid.

F-Droid's index has 80 MB, and a browser may not load it from another website. This list has what a search needs:

    {"version": 1, "time": SECONDS, "apps": [[package, signer, English name, German name, English text, German text, notes], ...]}

A German name or text is "" where there is none of its own. "notes" has a letter for what a school should know: "a" shows
advertising, "t" passes on data about the person, "n" needs a service on the internet that is not free software, "o" has no
version for Android 11. Apps without a version for the processors of tablets are left out. The signer is a hint for
android.json; which version there is, each tablet asks F-Droid itself.

The index is only taken with the signature of F-Droid (fdroid.pem, SHA-256
43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab, https://f-droid.org/docs/Release_Channels_and_Signing_Keys/).

    fdroid_apps.py OUTPUT
"""

import base64
import gzip
import hashlib
import io
import json
import pathlib
import re
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

REPO = "https://f-droid.org/repo"
CERTIFICATE = pathlib.Path(__file__).resolve().parent / "fdroid.pem"
LIMIT = 400 * 2 ** 20
TEXT = 120
ANDROID = 30                                    # the oldest version Guppy runs on
TABLETS = {"arm64-v8a", "armeabi-v7a", "armeabi"}
NOTES = {"Ads": "a", "Tracking": "t", "NonFreeNet": "n", "TetheredNet": "n"}
PACKAGE = re.compile(r"[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+")


def load(address):
    request = urllib.request.Request(address, headers={"Accept-Encoding": "gzip"})
    with urllib.request.urlopen(request, timeout=60) as answer:
        source = gzip.GzipFile(fileobj=answer) if answer.headers.get("Content-Encoding") == "gzip" else answer
        data = source.read(LIMIT + 1)
    if len(data) > LIMIT:
        raise ValueError("too large")
    return data


def digest_of(manifest, name):
    """The SHA-256 a signed file of a JAR names for [name]: "" is the manifest itself."""
    lines = manifest.replace("\r\n", "\n").replace("\n ", "").split("\n\n")
    if not name:
        found = re.search(r"^SHA-256-Digest-Manifest: (.+)$", lines[0], re.M)
    else:
        section = next((it for it in lines if re.search(rf"^Name: {re.escape(name)}$", it, re.M)), "")
        found = re.search(r"^SHA-256-Digest: (.+)$", section, re.M)
    if not found:
        raise ValueError("the signature does not cover " + (name or "the manifest"))
    return base64.b64decode(found[1])


def signed_entry(jar, certificate=CERTIFICATE):
    """entry.json out of entry.jar, if the owner of [certificate] has signed it."""
    with zipfile.ZipFile(io.BytesIO(jar)) as archive:
        names = archive.namelist()
        if len(set(names)) != len(names):
            raise ValueError("a name twice")
        block = next(name for name in names if re.fullmatch(r"META-INF/[^/]+\.(RSA|DSA|EC)", name))
        signed = archive.read(block.rsplit(".", 1)[0] + ".SF")
        manifest, entry, signature = archive.read("META-INF/MANIFEST.MF"), archive.read("entry.json"), archive.read(block)
    with tempfile.TemporaryDirectory() as folder:
        for name, data in (("signature", signature), ("signed", signed)):
            pathlib.Path(folder, name).write_bytes(data)
        # Only this one certificate counts, none that lies in the file, and so no chain is needed.
        subprocess.run(["openssl", "cms", "-verify", "-inform", "DER", "-in", f"{folder}/signature", "-content", f"{folder}/signed", "-binary",
                        "-nointern", "-certfile", str(certificate), "-noverify", "-out", "/dev/null"], check=True, stderr=subprocess.DEVNULL)
    if digest_of(signed.decode(), "") != hashlib.sha256(manifest).digest():
        raise ValueError("another manifest than the signed one")
    if digest_of(manifest.decode(), "entry.json") != hashlib.sha256(entry).digest():
        raise ValueError("another entry than the signed one")
    return json.loads(entry)


def text(texts, language, limit=TEXT):
    """In [language] ("de" is also "de-DE"), without line breaks."""
    found = next((value for key, value in sorted((texts or {}).items()) if key.split("-")[0] == language and value), "")
    found = " ".join("".join(ch if ch.isprintable() else " " for ch in found).split())
    return found if len(found) <= limit else found[:limit - 1].rstrip() + "…"


def app(package, data):
    """One line of the list, or None."""
    about = data["metadata"]
    signer = about.get("preferredSigner", "")
    versions = [it for it in data["versions"].values() if not it.get("releaseChannels") and signer in it["manifest"].get("signer", {}).get("sha256", [])]
    fits = [it for it in versions if not it["manifest"].get("nativecode") or TABLETS & set(it["manifest"]["nativecode"])]
    if not fits or not PACKAGE.fullmatch(package) or not re.fullmatch(r"[0-9a-f]{64}", signer):
        return None
    newest = max(fits, key=lambda it: it["manifest"]["versionCode"])
    notes = {NOTES[it] for it in newest.get("antiFeatures", {}) if it in NOTES}
    if all(it["manifest"].get("usesSdk", {}).get("minSdkVersion", 1) > ANDROID for it in fits):
        notes.add("o")
    names, summaries = about.get("name"), about.get("summary")
    english = text(names, "en") or text(names, "de") or package
    german, summary = text(names, "de"), text(summaries, "en")
    in_german = text(summaries, "de")
    return [package, signer, english, "" if german == english else german, summary, "" if in_german == summary else in_german, "".join(sorted(notes))]


def make(index):
    lines = [app(package, data) for package, data in index["packages"].items()]
    apps = sorted((it for it in lines if it), key=lambda it: (it[2].casefold(), it[0]))
    return {"version": 1, "time": index["repo"]["timestamp"] // 1000, "apps": apps}


def main(output):
    entry = signed_entry(load(REPO + "/entry.jar"))["index"]
    index = load(REPO + "/index-v2.json")
    if hashlib.sha256(index).hexdigest() != entry["sha256"]:
        raise SystemExit("F-Droid's index is not the signed one")
    result = make(json.loads(index))
    if len(result["apps"]) < 1000:
        raise SystemExit(f"only {len(result['apps'])} apps: the index has changed")
    path = pathlib.Path(output)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(result, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(result['apps'])} apps, {path.stat().st_size // 1024} KB")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    main(sys.argv[1])
