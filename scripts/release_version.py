#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The version of the app that is built from the commit checked out here, as lines for $GITHUB_OUTPUT.

    release_version.py testing         2027.01.01.1713    17130
    release_version.py stable 1.2.3    1.2.3              17131

Android only replaces an app with a higher version code. So it comes from the one thing that always grows on main, the
number of its commits: ten times that, and one more for a stable version. A stable version replaces every testing one up to
its own commit, and the testing version of a later commit replaces the stable one. Needs the whole history.
"""
import os
import re
import subprocess
import sys

STABLE = re.compile(r"(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,3})")


def git(*args, cwd=None):
    return subprocess.run(["git", *args], cwd=cwd, check=True, stdout=subprocess.PIPE, text=True, env={**os.environ, "TZ": "UTC0"}).stdout.strip()


def commits(revision="HEAD", cwd=None):
    if git("rev-parse", "--is-shallow-repository", cwd=cwd) != "false":
        raise ValueError("the history is not complete, its commits cannot be counted")
    return int(git("rev-list", "--count", revision, cwd=cwd))


def testing(revision="HEAD", cwd=None):
    """(name, code), the name with the day of the commit."""
    count = commits(revision, cwd)
    day = git("show", "-s", "--date=format-local:%Y.%m.%d", "--format=%cd", revision, cwd=cwd)
    return f"{day}.{count}", count * 10


def stable(name, revision="HEAD", cwd=None):
    if not STABLE.fullmatch(name):
        raise ValueError(f"{name!r} is not a version such as 1.2.3")
    return name, commits(revision, cwd) * 10 + 1


def main():
    try:
        kind, *rest = sys.argv[1:]
        name, code = {"testing": testing, "stable": stable}[kind](*rest)
    except (ValueError, KeyError, TypeError) as error:
        sys.exit(f"{error}\n\n{__doc__}")
    print(f"name={name}\ncode={code}")


if __name__ == "__main__":
    main()
