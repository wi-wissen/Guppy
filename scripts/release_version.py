#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Turns a release tag into the version name, the version code and the channel.

    v1.2.3        stable    1.2.3        1020399
    v1.2.3-rc.4   testing   1.2.3-rc.4   1020304

Android only replaces an app with a higher version code, so the codes must sort like the versions: a
release candidate comes before its stable version, and up to 98 of them fit in between.
"""

import re
import sys

TAG = re.compile(r"v(0|[1-9][0-9]*)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)(?:-rc\.([1-9][0-9]?))?")
MAX_CODE = 2_100_000_000  # the limit of Google Play


def parse(tag):
    """(name, code, channel) of TAG, or ValueError."""
    match = TAG.fullmatch(tag)
    if not match:
        raise ValueError(f"{tag!r} is not a release tag such as v1.2.3 or v1.2.3-rc.1")
    major, minor, patch = (int(part) for part in match.groups()[:3])
    candidate = match.group(4)
    if candidate == "99":
        raise ValueError("99 stands for the stable version, use at most rc.98")
    code = major * 1_000_000 + minor * 10_000 + patch * 100 + int(candidate or 99)
    if code > MAX_CODE:
        raise ValueError(f"{tag!r} is too high for a version code")
    return tag[1:], code, "testing" if candidate else "stable"


if __name__ == "__main__":
    try:
        name, code, channel = parse(sys.argv[1])
    except (ValueError, IndexError) as error:
        sys.exit(f"{error}\n\n{__doc__}")
    print(f"name={name}\ncode={code}\nchannel={channel}")
