#!/usr/bin/env python3
"""Whether an app contains what only the emulator tests may use, above all the hook that opens USB debugging again.

    check-test-hooks.py without <apk>      a release: fails if anything of it is there
    check-test-hooks.py with <apk>         the app for the emulators: fails if something is missing, so that a new name
                                           cannot make the check of the release empty
"""
import sys
import zipfile

# Names of classes the manifest names and texts of the hook. R8 renames neither.
MANIFEST = ("E2eReceiver",)
CODE = ("keep_usb", "usb_evidence", "GuppyE2e")


def found(apk):
    with zipfile.ZipFile(apk) as app:
        manifest = app.read("AndroidManifest.xml")
        code = b"".join(app.read(name) for name in app.namelist() if name.endswith(".dex"))
    if not code:
        raise SystemExit(f"{apk}: no code in it")
    # The compiled manifest has its texts in UTF-8 or in UTF-16.
    return {name for name in MANIFEST if name.encode() in manifest or name.encode("utf-16-le") in manifest} | \
        {name for name in CODE if name.encode() in code}


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in ("with", "without"):
        raise SystemExit(__doc__)
    there = found(sys.argv[2])
    wrong = there if sys.argv[1] == "without" else {*MANIFEST, *CODE} - there
    if wrong:
        raise SystemExit(f"{sys.argv[2]}: {'contains' if sys.argv[1] == 'without' else 'lacks'} {', '.join(sorted(wrong))}")
    print(f"{sys.argv[2]}: {sys.argv[1]} the hooks of the emulator tests, as it should be")


if __name__ == "__main__":
    main()
