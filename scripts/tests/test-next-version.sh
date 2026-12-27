#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# next-version.py with a small app and throwaway keys in a temporary directory.
set -euo pipefail
scripts=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
refused() { if "$@" >"$work/log" 2>&1; then echo "not refused: $*" >&2; exit 1; fi; }
tools=$(find "${ANDROID_HOME:?}/build-tools" -mindepth 1 -maxdepth 1 -name '[0-9]*' ! -name '*-*' | sort -V | tail -n 1)
platform=$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -n 1)
key() { keytool -genkeypair -keystore "$1" -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -dname CN=Test >/dev/null 2>&1; }

# app OUT KEY [LINK OPTIONS...]: signed, with one file packed and one as it is
app() {
    local out=$1 key=$2; shift 2
    echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.example.test"><uses-sdk android:minSdkVersion="30" android:targetSdkVersion="36"/><application android:label="a"/></manifest>' > "$work/AndroidManifest.xml"
    "$tools/aapt2" link --manifest "$work/AndroidManifest.xml" -I "$platform" -o "$work/raw.apk" "$@"
    python3 - "$work/raw.apk" <<'PYTHON'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], "a") as apk:
    apk.writestr("classes.dex", b"dex" * 5000, zipfile.ZIP_DEFLATED)
    apk.writestr("lib/x86_64/a.so", b"so" * 5000, zipfile.ZIP_STORED)
PYTHON
    "$tools/zipalign" -P 16 -f 4 "$work/raw.apk" "$work/aligned.apk"
    "$tools/apksigner" sign --ks "$key" --ks-pass pass:android --v4-signing-enabled false --out "$out" "$work/aligned.apk"
}
key "$work/debug.keystore"
key "$work/other.keystore"
export GUPPY_DEBUG_KEYSTORE=$work/debug.keystore

app "$work/app.apk" "$work/debug.keystore" --version-code 1 --version-name one
"$scripts/next-version.py" "$work/app.apk" "$work/next.apk" 70000 > "$work/log"
cat "$work/log"; grep -q '3 other files the same, same key' "$work/log" # with resources.arsc
grep -q "name='org.example.test' versionCode='70000' versionName='one'" <<< "$("$tools/aapt2" dump badging "$work/next.apk")"
grep -q "versionCode='1'" <<< "$("$tools/aapt2" dump badging "$work/app.apk")"

# An app from another key would be no update.
app "$work/foreign.apk" "$work/other.keystore" --version-code 1
refused "$scripts/next-version.py" "$work/foreign.apk" "$work/next.apk" 2
grep -q 'different keys' "$work/log"
# An app without a version code
app "$work/without.apk" "$work/debug.keystore"
refused "$scripts/next-version.py" "$work/without.apk" "$work/next.apk" 2
grep -q 'no version code' "$work/log"
echo "next-version.py: fine"
