#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# create-signing-key.sh and sign-apk.sh with throwaway keys in a temporary directory.
# test-signing.sh [UNSIGNED.apk]: without an APK it signs a small one of its own.
set -euo pipefail
scripts=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
refused() { if "$@" >"$work/log" 2>&1; then echo "not refused: $*" >&2; exit 1; fi; }

# shellcheck disable=SC2016  # the $ belongs to the password
export GUPPY_FINGERPRINT_FILE=$work/signer.sha256 GUPPY_KEY_PASSWORD='throwaway "$pass" word'
"$scripts/create-signing-key.sh" "$work/key" >"$work/log"
if grep -qF "$GUPPY_KEY_PASSWORD" "$work/log"; then echo "the password is in the output" >&2; exit 1; fi
grep -qE '^[0-9a-f]{64}$' "$GUPPY_FINGERPRINT_FILE"
[ "$(stat -c %a "$work/key/guppy-signing.p12")" = 600 ]
before=$(sha256sum "$work/key/guppy-signing.p12")
refused "$scripts/create-signing-key.sh" "$work/key"
refused "$scripts/create-signing-key.sh" "$work/key2"      # a second key
refused env GUPPY_KEY_PASSWORD=short GUPPY_FINGERPRINT_FILE="$work/other" "$scripts/create-signing-key.sh" "$work/key3"
refused env GUPPY_FINGERPRINT_FILE="$work/other" "$scripts/create-signing-key.sh" "$scripts/key"
rmdir "$scripts/key"
[ "$before" = "$(sha256sum "$work/key/guppy-signing.p12")" ]

apk=${1-}
if [ -z "$apk" ]; then
    # The smallest APK the tools accept: a binary manifest from aapt2.
    tools=$(find "${ANDROID_HOME:?}/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)
    platform=$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -n 1)
    echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.example.test"><uses-sdk android:minSdkVersion="30" android:targetSdkVersion="36"/><application/></manifest>' > "$work/AndroidManifest.xml"
    apk=$work/unsigned.apk
    "$tools/aapt2" link --manifest "$work/AndroidManifest.xml" -I "$platform" -o "$apk"
fi
GUPPY_KEYSTORE_BASE64=$(base64 < "$work/key/guppy-signing.p12")
export GUPPY_KEYSTORE_BASE64 GUPPY_KEYSTORE_PASSWORD=$GUPPY_KEY_PASSWORD
"$scripts/sign-apk.sh" "$apk" "$work/signed.apk"
[ -s "$work/signed.apk" ]
# Any other key is refused, and nothing is written.
printf '%064d\n' 0 > "$work/wrong"
refused env GUPPY_FINGERPRINT_FILE="$work/wrong" "$scripts/sign-apk.sh" "$apk" "$work/wrong.apk"
[ ! -e "$work/wrong.apk" ]
refused env GUPPY_KEYSTORE_PASSWORD=wrong "$scripts/sign-apk.sh" "$apk" "$work/wrong.apk"
refused env -u GUPPY_KEYSTORE_BASE64 "$scripts/sign-apk.sh" "$apk" "$work/wrong.apk"

# The apps for the emulators: the same signature for all files of one call, also over an older one.
cp "$work/signed.apk" "$work/one.apk"; cp "$apk" "$work/two.apk"
"$scripts/tests/sign-for-emulator.sh" "$work/one.apk" "$work/two.apk" >"$work/log"
[ "$(grep -c '^signed by ' "$work/log")" = 2 ]
[ "$(sort -u "$work/log" | wc -l)" = 1 ]
if grep -qF "$(cat "$GUPPY_FINGERPRINT_FILE")" "$work/log"; then echo "not a key of its own" >&2; exit 1; fi

# The preview app: another key every time, and none is left.
# "find" fails where it may not look, as in /tmp of GitHub's runners.
keys() { find "${TMPDIR:-/tmp}" -maxdepth 2 -name '*.p12' 2>/dev/null | sort || true; }
before=$(keys)
for run in 1 2; do env -u GUPPY_KEYSTORE_BASE64 -u GUPPY_KEYSTORE_PASSWORD "$scripts/sign-preview.sh" "$apk" 0.1.0-preview.7 "$work/preview$run" >"$work/log"; done
[ -s "$work/preview1/guppy-0.1.0-preview.7.apk" ]
grep -qE '^[0-9a-f]{64}$' "$work/preview1/signer.sha256"
if cmp -s "$work/preview1/signer.sha256" "$work/preview2/signer.sha256"; then echo "the same key twice" >&2; exit 1; fi
[ "$before" = "$(keys)" ]
refused "$scripts/sign-preview.sh" "$apk" "../x" "$work/preview3"
echo "signing works"
