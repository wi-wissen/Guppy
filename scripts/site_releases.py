#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Puts the released app next to the pages of the web installer.

Asks GitHub (through "gh") for the newest stable release and the newest release candidate, downloads the
APK files, compares them with SHA256SUMS of the release and writes apk/releases.json, which
web/src/installer/release.ts reads. A candidate that is older than the stable version is left out.

For the updates of the app it also writes app/stable.json and app/testing.json (android/app/API.md). A tablet
on "testing" gets the stable version when that is newer.

As long as nothing is released, --preview DIRECTORY offers the app that scripts/sign-preview.sh has put there. It
gets no app/*.json: a preview is never updated.

    site_releases.py --repo wi-wissen/guppy --site web/dist --url https://guppy.wi7.net/ [--preview DIRECTORY]
    site_releases.py --repo wi-wissen/guppy --released
"""

import argparse
import hashlib
import json
import pathlib
import shutil
import subprocess
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import release_version  # noqa: E402


SIGNER = pathlib.Path(__file__).resolve().parent.parent / "android" / "signer.sha256"


def gh(*args):
    return subprocess.run(["gh", *args], check=True, stdout=subprocess.PIPE).stdout


def newest(releases):
    """{channel: (code, version, release)} of the releases that have a valid tag and are published."""
    best = {}
    for release in releases:
        if release["draft"]:
            continue
        try:
            name, code, channel = release_version.parse(release["tag_name"])
        except ValueError:
            continue
        if channel == "stable" and release["prerelease"]:
            continue  # not yet released by the maintainer
        if channel not in best or code > best[channel][0]:
            best[channel] = (code, name, release)
    if "stable" in best and "testing" in best and best["testing"][0] < best["stable"][0]:
        del best["testing"]
    return best


def checksums(text):
    """{file name: sha256} of a SHA256SUMS file."""
    sums = {}
    for line in text.splitlines():
        digest, _, name = line.partition("  ")
        sums[name.strip()] = digest.strip().lower()
    return sums


def fetch(repo, release, channel, version, code, target, download):
    """Writes the APK of RELEASE to TARGET and returns its entry for releases.json. A copy named after the
    channel keeps its address, for QR codes."""
    file = f"guppy-{version}.apk"
    assets = {asset["name"]: asset["id"] for asset in release["assets"]}
    for name in (file, "SHA256SUMS"):
        if name not in assets:
            raise SystemExit(f"{release['tag_name']} has no {name}")
    data = download(repo, assets[file])
    digest = hashlib.sha256(data).hexdigest()
    if checksums(download(repo, assets["SHA256SUMS"]).decode()).get(file) != digest:
        raise SystemExit(f"{file} does not match SHA256SUMS")
    (target / file).write_bytes(data)
    shutil.copyfile(target / file, target / f"guppy-{channel}.apk")
    return {"version": version, "code": code, "file": file, "size": len(data), "sha256": digest}


def download_asset(repo, asset):
    return gh("api", "-H", "Accept: application/octet-stream", f"repos/{repo}/releases/assets/{asset}")


def write_updates(site, url, best, entries):
    """app/<channel>.json: the newest version a tablet of the channel may install."""
    (site / "app").mkdir(exist_ok=True)
    for channel, sources in (("stable", ["stable"]), ("testing", ["testing", "stable"])):
        source = next((name for name in sources if name in best), None)
        if source:
            update = {"version_name": best[source][1], "version_code": best[source][0],
                      "url": f"{url.rstrip('/')}/apk/{entries[source]['file']}", "sha256": entries[source]["sha256"]}
            (site / "app" / f"{channel}.json").write_text(json.dumps(update, indent=2) + "\n")


def add_preview(directory, target):
    """Takes guppy-VERSION.apk and signer.sha256 of DIRECTORY and returns the content of releases.json."""
    [apk] = directory.glob("guppy-*.apk")
    shutil.copyfile(apk, target / apk.name)
    data = apk.read_bytes()
    version = apk.stem.removeprefix("guppy-")
    # site.yml counts both up together: 0.1.0-preview.23 has the version code 23.
    return {"preview": {"version": version, "code": int(version.rsplit(".", 1)[1]), "file": apk.name, "size": len(data),
                        "sha256": hashlib.sha256(data).hexdigest()},
            "signer": (directory / "signer.sha256").read_text().strip()}


def build(repo, site, releases, url, download=download_asset, signer=SIGNER, preview=None):
    target = site / "apk"
    target.mkdir(parents=True, exist_ok=True)
    best = newest(releases)
    result = {channel: fetch(repo, release, channel, version, code, target, download)
              for channel, (code, version, release) in sorted(best.items())}
    write_updates(site, url, best, result)
    if result and signer.exists():
        # Public: the fingerprint every APK here is signed with.
        result["signer"] = signer.read_text().strip()
    if not result and preview:
        result = add_preview(preview, target)
    (target / "releases.json").write_text(json.dumps(result, indent=2) + "\n")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--url", help="the address the site will have")
    parser.add_argument("--site", type=pathlib.Path)
    parser.add_argument("--preview", type=pathlib.Path, help="the app to offer as long as nothing is released")
    parser.add_argument("--released", action="store_true", help="only print true or false: is there a release?")
    args = parser.parse_args()
    releases = json.loads(gh("api", f"repos/{args.repo}/releases?per_page=100"))
    if args.released:
        print(str(bool(newest(releases))).lower())
        return
    if not args.site or not args.url:
        parser.error("--site and --url are needed")
    print(json.dumps(build(args.repo, args.site, releases, args.url, preview=args.preview), indent=2))


if __name__ == "__main__":
    main()
