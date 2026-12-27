#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Creates the permanent signing key of Guppy. Only the maintainer runs this, once, on their own computer:
# every update must carry the same signature, and a lost key means that every tablet has to be reset.
#
#   scripts/create-signing-key.sh DIRECTORY            create the key in DIRECTORY (outside the repository)
#   scripts/create-signing-key.sh --upload DIRECTORY   store it as GitHub secrets (needs "gh auth login")
#
# DIRECTORY gets guppy-signing.p12, encrypted with the password you choose. Keep a copy of the file on two
# offline media and the password in a password manager, not next to them. android/signer.sha256 gets the
# public fingerprint of the certificate; commit it. docs/RELEASING.md has the whole procedure.
#
# Needs a JDK (keytool). GUPPY_KEY_PASSWORD, if set, is taken instead of asking.
set -euo pipefail

cd "$(dirname "$0")/.."
repo=$PWD
cd - >/dev/null
alias_name=guppy
fingerprint_file=${GUPPY_FINGERPRINT_FILE:-$repo/android/signer.sha256}

die() { echo "$*" >&2; exit 1; }

upload=false
if [ "${1-}" = --upload ]; then upload=true; shift; fi
[ $# -eq 1 ] || die "usage: $0 [--upload] DIRECTORY"
command -v keytool >/dev/null || die "keytool is missing: install a JDK"

umask 077
mkdir -p "$1"
dir=$(cd "$1" && pwd -P)
case $dir/ in "$(cd "$repo" && pwd -P)"/*) die "choose a directory outside the repository" ;; esac
key=$dir/guppy-signing.p12

password=${GUPPY_KEY_PASSWORD-}
if [ -z "$password" ]; then
    read -rsp "Password of the key: " password; echo
    if [ "$upload" = false ]; then
        read -rsp "Once more: " again; echo
        [ "$password" = "$again" ] || die "the passwords differ"
    fi
fi
[ ${#password} -ge 16 ] || die "use at least 16 characters"
# keytool reads it from the environment, so that it is not in the list of processes.
export GUPPY_KEY_PASSWORD=$password

fingerprint() {
    keytool -list -v -keystore "$key" -storetype PKCS12 -storepass:env GUPPY_KEY_PASSWORD -alias "$alias_name" 2>/dev/null |
        sed -n 's/^[[:space:]]*SHA256: //p' | head -n 1 | tr -d ':' | tr 'A-F' 'a-f'
}

if [ "$upload" = true ]; then
    [ -f "$key" ] || die "$key does not exist"
    [ "$(fingerprint)" = "$(cat "$fingerprint_file")" ] || die "wrong password, or not the key of $fingerprint_file"
    command -v gh >/dev/null || die "gh is missing: https://cli.github.com"
    cd "$repo"
    # Without this rule anyone who can push a tag could release.
    reviewers=$(gh api "repos/{owner}/{repo}/environments/stable" \
        --jq '[.protection_rules[]? | select(.type == "required_reviewers") | .reviewers[]?] | length') || reviewers=0
    [ "${reviewers:-0}" -gt 0 ] || die "first create the environment \"stable\" with a required reviewer: docs/RELEASING.md"
    for environment in stable testing; do
        base64 < "$key" | gh secret set GUPPY_KEYSTORE_BASE64 --env "$environment"
        printf %s "$password" | gh secret set GUPPY_KEYSTORE_PASSWORD --env "$environment"
    done
    echo "Stored in the environments stable and testing."
    exit 0
fi

[ ! -e "$key" ] || die "$key exists already and will not be replaced"
[ ! -s "$fingerprint_file" ] || die "$fingerprint_file names a key already. A second key would end all updates."

# 100 years: Android checks the certificate's dates only loosely, but an update after the end is refused by stores.
keytool -genkeypair -keystore "$key" -storetype PKCS12 -storepass:env GUPPY_KEY_PASSWORD -alias "$alias_name" \
    -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 36500 -dname "CN=Guppy, O=Goldfish OS" 2>/dev/null
digest=$(fingerprint)
[ ${#digest} -eq 64 ] || die "the new key cannot be read"
echo "$digest" > "$fingerprint_file"
chmod 644 "$fingerprint_file"

cat <<END
The key is in $key
Fingerprint (SHA-256): $digest

Next:
 1. Copy guppy-signing.p12 to two offline media. Put the password into your password manager.
 2. Commit android/signer.sha256. It is public.
 3. $0 --upload $dir
END
