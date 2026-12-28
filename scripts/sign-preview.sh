#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Signs the preview app of the website: sign-preview.sh UNSIGNED.apk VERSION DIRECTORY
#
# With a key that is made here and deleted at the end. Nobody has it afterwards: such an app can never be updated, and a
# tablet with it has to be reset before it can take a released version. This is not the key of the releases
# (scripts/create-signing-key.sh), and site_releases.py leaves the preview out as soon as something is released.
# DIRECTORY gets guppy-VERSION.apk and signer.sha256. Needs a JDK and the Android build tools (ANDROID_HOME).
set -euo pipefail

die() { echo "$*" >&2; exit 1; }
[ $# -eq 3 ] || die "usage: $0 UNSIGNED.apk VERSION DIRECTORY"
[[ $2 =~ ^[0-9A-Za-z][0-9A-Za-z.-]*$ ]] || die "not a version: $2"

umask 077
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
GUPPY_KEYSTORE_PASSWORD=$(head -c 32 /dev/urandom | base64)
export GUPPY_KEYSTORE_PASSWORD GUPPY_FINGERPRINT_FILE=$work/signer.sha256
keytool -genkeypair -keystore "$work/key.p12" -storetype PKCS12 -storepass:env GUPPY_KEYSTORE_PASSWORD -alias guppy \
    -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 3650 -dname "CN=Guppy preview for tests only" 2>/dev/null
keytool -exportcert -keystore "$work/key.p12" -storetype PKCS12 -storepass:env GUPPY_KEYSTORE_PASSWORD -alias guppy 2>/dev/null |
    sha256sum | cut -d ' ' -f 1 > "$GUPPY_FINGERPRINT_FILE"

mkdir -p "$3"
GUPPY_KEYSTORE_BASE64=$(base64 < "$work/key.p12") "$(dirname "$0")/sign-apk.sh" "$1" "$3/guppy-$2.apk"
install -m 644 "$GUPPY_FINGERPRINT_FILE" "$3/signer.sha256"
