#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Loads Android's system image for the emulator before the emulator is started, and tries again if it arrives broken.
#
#   load-system-image.sh API [TARGET]       (TARGET: google_apis)
#
# Seen twice on 2026-12-27: "Error on ZipFile unknown archive" from sdkmanager. The emulator then failed with "could not
# connect to TCP port 5554", which says nothing about the reason. GUPPY_SDKMANAGER replaces sdkmanager in the test.
set -euo pipefail
api=${1:?} target=${2:-google_apis}
sdk=${ANDROID_HOME:?}
package="system-images;android-$api;$target;x86_64"
folder=$sdk/system-images/android-$api/$target/x86_64
sdkmanager=${GUPPY_SDKMANAGER:-$sdk/cmdline-tools/latest/bin/sdkmanager}

whole() { [ -s "$folder/system.img" ] && [ -s "$folder/package.xml" ]; }
for try in 1 2 3; do
    if { yes || true; } | "$sdkmanager" --install "$package" --channel=0 > /dev/null && whole; then
        echo "$package is there (try $try)"
        exit 0
    fi
    echo "::warning::$package did not arrive whole (try $try of 3)"
    # What is left of it, or the next try would go on with it.
    rm -rf "$folder" "$sdk/.temp" "$sdk/.downloadIntermediates"
    [ "$try" = 3 ] || sleep "${GUPPY_PAUSE:-$((try * 10))}"
done
echo "::error::Android's system image could not be loaded: $package. The emulator was not started; this is not a fault of the app."
exit 1
