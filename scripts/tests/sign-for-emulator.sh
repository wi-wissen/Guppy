#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Signs the apps for the emulator tests as a release is signed: sign-for-emulator.sh APK...
# With the same scripts, but with a key that is made here and thrown away. So the tests that install an update over the app
# before also say that our way of signing makes one. All files of one call get the same signature.
set -euo pipefail
scripts=$(cd "$(dirname "$0")/.." && pwd)
umask 077
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
GUPPY_KEY_PASSWORD=$(head -c 32 /dev/urandom | base64)
export GUPPY_KEY_PASSWORD GUPPY_FINGERPRINT_FILE=$work/signer.sha256
"$scripts/create-signing-key.sh" "$work/key" >/dev/null
GUPPY_KEYSTORE_BASE64=$(base64 < "$work/key/guppy-signing.p12")
export GUPPY_KEYSTORE_BASE64 GUPPY_KEYSTORE_PASSWORD=$GUPPY_KEY_PASSWORD
for apk in "$@"; do
    "$scripts/sign-apk.sh" "$apk" "$work/signed.apk"
    install -m 644 "$work/signed.apk" "$apk"
done
