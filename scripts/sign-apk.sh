#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Signs a release: sign-apk.sh UNSIGNED.apk SIGNED.apk
# Takes the key from GUPPY_KEYSTORE_BASE64 and GUPPY_KEYSTORE_PASSWORD and refuses any key but the one in
# android/signer.sha256. Needs the Android build tools (ANDROID_HOME).
set -euo pipefail

fingerprint_file=${GUPPY_FINGERPRINT_FILE:-$(dirname "$0")/../android/signer.sha256}
die() { echo "$*" >&2; exit 1; }
[ $# -eq 2 ] || die "usage: $0 UNSIGNED.apk SIGNED.apk"
if [ -z "${GUPPY_KEYSTORE_BASE64-}" ] || [ -z "${GUPPY_KEYSTORE_PASSWORD-}" ]; then
    die "the signing key is missing, see docs/RELEASING.md"
fi
[ -s "$fingerprint_file" ] || die "$fingerprint_file is missing, see docs/RELEASING.md"
tools=$(find "${ANDROID_HOME:?}/build-tools" -mindepth 1 -maxdepth 1 -name '[0-9]*' ! -name '*-*' | sort -V | tail -n 1)

umask 077
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
printf %s "$GUPPY_KEYSTORE_BASE64" | base64 -d > "$work/key.p12"
unset GUPPY_KEYSTORE_BASE64

"$tools/zipalign" -P 16 -f 4 "$1" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$work/key.p12" --ks-type PKCS12 --ks-key-alias guppy \
    --ks-pass env:GUPPY_KEYSTORE_PASSWORD --v4-signing-enabled false --out "$work/signed.apk" "$work/aligned.apk"
unset GUPPY_KEYSTORE_PASSWORD
"$tools/zipalign" -c -P 16 4 "$work/signed.apk"
found=$("$tools/apksigner" verify --print-certs "$work/signed.apk" | sed -n 's/^.*certificate SHA-256 digest: //p')
[ "$found" = "$(cat "$fingerprint_file")" ] || die "the signature is not the one of $fingerprint_file"
install -m 644 "$work/signed.apk" "$2"
echo "signed by $found"
