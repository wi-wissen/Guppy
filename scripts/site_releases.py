#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Decides which apps the website offers, and puts them next to the pages of the web installer.

"stable" is the newest GitHub release v1.2.3. "testing" is built from main (site.yml) and lies nowhere but on the website:
what is there now is asked from the website itself.

    site_releases.py plan --repo OWNER/NAME --url ADDRESS --key true|false
        Lines for $GITHUB_OUTPUT. "mode" says what happens with the app for testing:
          build     the app of this commit is new and has passed the tests: build and sign it as "name" and "code"
          keep      take over the one that is there: it is the same app, or the new one has not passed the tests yet
          none      the stable version is as new
          preview   the signing key is missing, or nothing has passed the tests yet: as before, a throwaway signature
    site_releases.py build --repo OWNER/NAME --url ADDRESS --site web/dist [--testing DIRECTORY | --keep | --preview DIRECTORY]
        DIRECTORY has guppy-VERSION.apk. Writes apk/ with releases.json, which web/src/installer/release.ts reads, and
        app/stable.json and app/testing.json for the updates of the app (android/app/API.md).

A tablet on "testing" gets the stable version when that is newer. One on "stable", where every new tablet is, gets the testing
version as long as there is no stable one. Needs the whole history with its tags, and "gh".
"""
import argparse
import hashlib
import json
import pathlib
import shutil
import subprocess
import sys
import urllib.error
import urllib.request

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import app_source  # noqa: E402
import release_version  # noqa: E402

SIGNER = pathlib.Path(__file__).resolve().parent.parent / "android" / "signer.sha256"


def gh(*args):
    return subprocess.run(["gh", *args], check=True, stdout=subprocess.PIPE).stdout


def load(address):
    """What is at an address, None if nothing is. Any other fault ends the run: the app for testing must not vanish."""
    try:
        with urllib.request.urlopen(urllib.request.Request(address, headers={"Cache-Control": "no-cache"}), timeout=60) as answer:
            return answer.read()
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise


def newest(releases, cwd=None):
    """(name, code, release) of the newest stable release that is published, or None."""
    best = None
    for release in releases:
        name = release["tag_name"].removeprefix("v")
        if release["draft"] or release["prerelease"] or release["tag_name"] == name or not release_version.STABLE.fullmatch(name):
            continue
        _, code = release_version.stable(name, f"refs/tags/v{name}", cwd)
        if best is None or code > best[1]:
            best = (name, code, release)
    return best


def offered(url, signer, load=load, mark=""):
    """The app for testing that is on the website now, or None. One with another signature does not count."""
    data = load(f"{url.rstrip('/')}/apk/releases.json{mark}")
    there = json.loads(data) if data else {}
    return there.get("testing") if there.get("signer") == signer else None


def plan(key, stable, testing, source, tested, version, cwd=None):
    """(mode, why). STABLE as from newest(), TESTING as from offered(), TESTED: a function that is asked only if needed."""
    highest = max([0, *([stable[1]] if stable else []), *([testing["code"]] if testing else [])])
    if not key:
        return ("none", "the signing key is missing") if stable else ("preview", "the signing key is missing")
    if stable and stable[1] == highest and app_source.source(f"refs/tags/v{stable[0]}", cwd) == source:
        return "none", f"{stable[0]} is the same app"
    if testing and testing["code"] == highest and testing.get("source") == source:
        return "keep", f"{testing['version']} is the same app"
    if tested():
        if version[1] <= highest:
            raise SystemExit(f"{version[0]} has the version code {version[1]}, but {highest} is out already. Has the history of main been changed?")
        return "build", f"{version[0]} is new"
    if testing:
        return "keep", f"the app of this commit has not passed the tests yet, {testing['version']} stays"
    return ("none" if stable else "preview"), "the app of this commit has not passed the tests yet"


def checksums(text):
    """{file name: sha256} of a SHA256SUMS file."""
    sums = {}
    for line in text.splitlines():
        digest, _, name = line.partition("  ")
        sums[name.strip()] = digest.strip().lower()
    return sums


def download_asset(repo, asset):
    return gh("api", "-H", "Accept: application/octet-stream", f"repos/{repo}/releases/assets/{asset}")


def entry(target, channel, version, code, data, **more):
    """Writes the APK to TARGET and returns what releases.json says about it. A copy named after the channel keeps its
    address, for QR codes."""
    file = f"guppy-{version}.apk"
    (target / file).write_bytes(data)
    if channel:
        shutil.copyfile(target / file, target / f"guppy-{channel}.apk")
    return {"version": version, "code": code, "file": file, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(), **more}


def released(repo, stable, target, download):
    name, code, release = stable
    file = f"guppy-{name}.apk"
    assets = {asset["name"]: asset["id"] for asset in release["assets"]}
    for it in (file, "SHA256SUMS"):
        if it not in assets:
            raise SystemExit(f"{release['tag_name']} has no {it}")
    data = download(repo, assets[file])
    if checksums(download(repo, assets["SHA256SUMS"]).decode()).get(file) != hashlib.sha256(data).hexdigest():
        raise SystemExit(f"{file} does not match SHA256SUMS")
    return entry(target, "stable", name, code, data)


def kept(url, testing, target, load):
    """The app that is on the website stays there, byte for byte."""
    data = load(f"{url.rstrip('/')}/apk/{testing['file']}")
    if data is None or hashlib.sha256(data).hexdigest() != testing["sha256"]:
        raise SystemExit(f"{testing['file']} on the website is missing or damaged")
    return entry(target, "testing", testing["version"], testing["code"], data, source=testing["source"])


def only_apk(directory):
    [apk] = directory.glob("guppy-*.apk")
    return apk.stem.removeprefix("guppy-"), apk.read_bytes()


def write_updates(site, url, entries):
    """app/<channel>.json: the newest version a tablet of the channel may install."""
    (site / "app").mkdir(exist_ok=True)
    both = sorted((entries[name] for name in ("stable", "testing") if name in entries), key=lambda it: it["code"])
    for channel, it in (("stable", entries.get("stable") or entries.get("testing")), ("testing", both[-1] if both else None)):
        if it:
            update = {"version_name": it["version"], "version_code": it["code"], "url": f"{url.rstrip('/')}/apk/{it['file']}", "sha256": it["sha256"]}
            (site / "app" / f"{channel}.json").write_text(json.dumps(update, indent=2) + "\n")


def build(repo, site, url, stable, signer, testing=None, keep=None, preview=None, source="", code=0, download=download_asset, load=load):
    target = site / "apk"
    target.mkdir(parents=True, exist_ok=True)
    result = {}
    if stable:
        result["stable"] = released(repo, stable, target, download)
    if testing:
        name, data = only_apk(testing)
        result["testing"] = entry(target, "testing", name, code, data, source=source)
    elif keep:
        result["testing"] = kept(url, keep, target, load)
    if "stable" in result and "testing" in result and result["testing"]["code"] < result["stable"]["code"]:
        del result["testing"]
        (target / "guppy-testing.apk").unlink()
    write_updates(site, url, result)
    if result:
        result["signer"] = signer  # public: the fingerprint every APK here is signed with
    elif preview:
        # Gets no app/*.json: it is never updated. site.yml counts both up together: 0.1.0-preview.23 has the code 23.
        name, data = only_apk(preview)
        result = {"preview": entry(target, None, name, int(name.rsplit(".", 1)[1]), data), "signer": (preview / "signer.sha256").read_text().strip()}
    (target / "releases.json").write_text(json.dumps(result, indent=2) + "\n")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("what", choices=("plan", "build"))
    parser.add_argument("--repo", required=True)
    parser.add_argument("--url", required=True, help="the address of the website")
    parser.add_argument("--key", choices=("true", "false"), default="false", help="is the signing key there?")
    parser.add_argument("--site", type=pathlib.Path)
    which = parser.add_mutually_exclusive_group()
    which.add_argument("--testing", type=pathlib.Path, help="the signed app of this commit")
    which.add_argument("--keep", action="store_true", help="the app for testing that is on the website stays")
    which.add_argument("--preview", type=pathlib.Path, help="the app with a throwaway signature")
    args = parser.parse_args()
    signer = SIGNER.read_text().strip()
    stable = newest(json.loads(gh("api", f"repos/{args.repo}/releases?per_page=100")))
    source, version = app_source.source(), release_version.testing()
    # Another address each time, so that no cache answers.
    there = offered(args.url, signer, mark=f"?commit={release_version.git('rev-parse', 'HEAD')}")
    if args.what == "plan":
        mode, why = plan(args.key == "true", stable, there, source, lambda: app_source.tested(source, app_source.runs(args.repo), args.repo), version)
        print(f"mode={mode}\nname={version[0]}\ncode={version[1]}")
        print(f"App for testing: {mode}, {why}", file=sys.stderr)
        return
    if not args.site:
        parser.error("--site is needed")
    if args.keep and not there:
        raise SystemExit("the app for testing is no longer on the website")
    print(json.dumps(build(args.repo, args.site, args.url, stable, signer, args.testing, there if args.keep else None, args.preview, source, version[1]), indent=2))


if __name__ == "__main__":
    main()
