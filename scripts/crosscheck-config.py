#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Compares shared/config-fixtures with the original checks, goldfish_config.py of Goldfish OS.

The files both systems know must be judged alike: the same lines, the same texts in both languages
("goldfish": "same"). Where Guppy is stricter on purpose ("stricter"), the original must differ, so that
an entry does not outlive its reason. Needs Python 3.13 or later, whose JSON messages Goldfish OS uses.
"""

import argparse
import json
import pathlib
import sys

LOOKS = pathlib.Path(__file__).resolve().parent.parent / "shared" / "look-fixtures" / "looks.json"
FIXTURES = pathlib.Path(__file__).resolve().parent.parent / "shared" / "config-fixtures"


def original(goldfish_config, topic, raw):
    """[[line, en, de], ...] as Goldfish OS reports them, or the exception it stops with."""
    try:
        problems = goldfish_config.check_document(topic, goldfish_config.parse(f"{topic}.json", raw))
    except goldfish_config.ConfigError as error:
        problems = error.problems
    except (ValueError, KeyError) as error:
        return f"stops with {type(error).__name__}"
    return [[p.line, p.english, p.german] for p in problems]


def check_looks(goldfish_appearance):
    """.goldfish.json of a person, read by both systems. Returns the number of files and of failures."""
    looks = json.loads(LOOKS.read_bytes())
    cases = [c for c in looks["cases"] if c["file"] == goldfish_appearance.FILE_NAME]
    failures = 0
    for case in cases:
        theirs = goldfish_appearance.parse(case["text"].encode(), set(looks["wallpapers"][case["file"]]))
        if theirs != case["look"]:
            failures += 1
            print(f"{case['file']}, {case['name']}:\n  Guppy:       {case['look']}\n  Goldfish OS: {theirs}", file=sys.stderr)
    return len(cases), failures


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--goldfish", required=True, type=pathlib.Path, help="a checkout of goldfish-os")
    args = parser.parse_args()
    if sys.version_info < (3, 13):
        parser.error("needs Python 3.13 or later")
    sys.dont_write_bytecode = True
    sys.path.insert(0, str(args.goldfish / "system" / "usr" / "lib" / "goldfish"))
    import goldfish_appearance
    import goldfish_config

    counts = {"same": 0, "stricter": 0, "none": 0}
    looks, failures = check_looks(goldfish_appearance)
    for entry in json.loads((FIXTURES / "expectations.json").read_bytes())["files"]:
        kind = entry["goldfish"]
        counts[kind] += 1
        if kind == "none":
            continue
        ours = [[p["line"], p["en"], p["de"]] for p in entry["problems"]]
        topic = entry["as"].removesuffix(".json")
        theirs = original(goldfish_config, topic, (FIXTURES / entry["file"]).read_bytes())
        if (ours == theirs) != (kind == "same"):
            failures += 1
            print(f"{entry['file']} ({kind}):\n  Guppy:       {ours}\n  Goldfish OS: {theirs}", file=sys.stderr)
    print(f"{counts['same']} files judged alike, {counts['stricter']} stricter on purpose, "
          f"{counts['none']} unknown to Goldfish OS, {looks} appearances of a person, {failures} failures")
    return 1 if failures or not counts["same"] or not looks else 0


if __name__ == "__main__":
    sys.exit(main())
