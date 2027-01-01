#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""What the app is built from, as one number, and whether it has passed the tests.

    app_source.py source [REVISION]        the number: two commits with the same one make the same app
    app_source.py tested --repo OWNER/NAME fails unless the workflow "CI" was green on main for the app of this commit

Documentation, tests and the website do not change the app. So a commit that has no run of its own counts as tested if an
earlier one with the same app is. Only runs of main count: that of a pull request leaves tests out. Needs the whole history,
and "gh" for the second.
"""
import argparse
import hashlib
import json
import re
import subprocess
import sys

NOT_THE_APP = re.compile(r"android/e2e/|android/([^/]+/)*src/(test|androidTest)/|android/signer\.sha256$|.*\.md$")


def source(revision="HEAD", cwd=None):
    """None for a commit that is not here."""
    listed = subprocess.run(["git", "ls-tree", "-r", "-z", "--full-tree", revision, "--", "android/"], cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    if listed.returncode:
        return None
    files = [it for it in listed.stdout.decode().split("\0") if it and not NOT_THE_APP.match(it.split("\t", 1)[1])]
    return hashlib.sha256("\n".join(files).encode()).hexdigest() if files else None


def runs(repo):
    """The last green runs of the tests on main."""
    answer = subprocess.run(["gh", "api", f"repos/{repo}/actions/workflows/ci.yml/runs?branch=main&status=success&per_page=50"],
                            check=True, stdout=subprocess.PIPE).stdout
    return json.loads(answer)["workflow_runs"]


def tested(wanted, green, repo, cwd=None):
    """The address of the run in which the app WANTED has passed, or None."""
    for run in green:
        own = (run.get("head_repository") or {}).get("full_name", "").lower() == repo.lower()
        if own and run["event"] in ("push", "workflow_dispatch") and run["head_branch"] == "main" and source(run["head_sha"], cwd) == wanted:
            return run["html_url"]
    return None


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("what", choices=("source", "tested"))
    parser.add_argument("revision", nargs="?", default="HEAD")
    parser.add_argument("--repo")
    args = parser.parse_args()
    wanted = source(args.revision)
    if not wanted:
        sys.exit(f"{args.revision}: no app in it")
    if args.what == "source":
        print(wanted)
        return
    run = tested(wanted, runs(args.repo or parser.error("--repo is needed")), args.repo)
    if not run:
        sys.exit("The app of this commit has not passed the tests: wait until CI on main is green, or start it by hand.")
    print(f"tested in {run}")


if __name__ == "__main__":
    main()
