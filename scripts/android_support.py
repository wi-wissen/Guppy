#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Until when Google makes security updates for the versions of Android.

    android_support.py OUT      writes the file for the website (app/android-support.json)
    android_support.py --check  says whether the list in the repository is still right; only a warning
    android_support.py --update takes the newest dates into the repository

The dates come from endoflife.date (MIT licence, https://endoflife.date/android), out of its repository. No device of a
school asks there: the tablets read the file on Guppy's website, and without it the one they were built with.
If the source is away or looks different, OUT gets the list of the repository.
"""
import datetime
import json
import os
import pathlib
import re
import sys
import urllib.request

SOURCE = "https://raw.githubusercontent.com/endoflife-date/endoflife.date/master/products/android.md"
BUILT_IN = pathlib.Path(__file__).resolve().parent.parent / "shared/support/android-support.json"
FIRST = 30  # Android 11, the oldest one Guppy runs on


def read(text):
    """SDK version to the last day, of the versions that have one. Raises ValueError if the page is not as expected."""
    ends, seen = {}, set()
    for block in re.split(r"(?m)^ {0,2}- releaseCycle:", text)[1:]:
        found = {key: value.strip().strip("\"'") for key, value in re.findall(r"(?m)^ +(apiVersion|eol): *([^#\n]+)", block)}
        if not found.get("apiVersion", "").isdigit() or int(found["apiVersion"]) < FIRST:
            continue
        seen.add(int(found["apiVersion"]))
        if re.fullmatch(r"\d{4}-\d\d-\d\d", found.get("eol", "")):
            ends[int(found["apiVersion"])] = datetime.date.fromisoformat(found["eol"]).isoformat()
        elif found.get("eol") != "false":
            raise ValueError(f"no date for API {found['apiVersion']}: {found.get('eol')}")
    if not {30, 31, 33} <= set(ends) or not {34, 35, 36} <= seen:
        raise ValueError(f"versions are missing: {sorted(seen)}")
    return ends


def content(ends):
    about = {"source": "https://endoflife.date/android", "licence": "MIT, (c) endoflife.date contributors"}
    return json.dumps({**about, "ends": {str(sdk): ends[sdk] for sdk in sorted(ends)}}, indent=2) + "\n"


def newest():
    with urllib.request.urlopen(SOURCE, timeout=20) as answer:
        return content(read(answer.read(1_000_000).decode()))


def main(what):
    here = BUILT_IN.read_text()
    try:
        text = newest()
    except (OSError, ValueError) as error:
        print(f"::warning::No dates from endoflife.date, the list of the repository stays: {error}")
        text = here
    if what == "--check":
        if text != here:
            print("::warning::Newer dates for the versions of Android: scripts/android_support.py --update")
        return
    out = BUILT_IN if what == "--update" else pathlib.Path(what)
    out.parent.mkdir(parents=True, exist_ok=True)
    new = out.with_name(out.name + ".new")
    new.write_text(text)
    os.replace(new, out)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
