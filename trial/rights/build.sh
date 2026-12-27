#!/usr/bin/env bash
# build.sh <out.apk> <folder>: the trial app with the SDK's own tools and a throwaway key.
set -euo pipefail
cd "$(dirname "$0")/$2"
out=$1
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
platform=$(ls -d "$ANDROID_HOME"/platforms/android-3[6-9]* | sort -V | tail -1)/android.jar
work=$(mktemp -d)
"$tools/aapt2" compile --dir res -o "$work/res.zip"
"$tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml -o "$work/app.apk" "$work/res.zip"
javac -Xlint:-options --release 17 -cp "$platform" -d "$work/classes" src/trial/*.java
"$tools/d8" --min-api 30 --lib "$platform" --output "$work" $(find "$work/classes" -name '*.class')
(cd "$work" && zip -q app.apk classes.dex)
"$tools/zipalign" -f 4 "$work/app.apk" "$work/aligned.apk"
keytool -genkeypair -keystore "$work/key.p12" -storepass trial-only -alias trial -keyalg EC -dname CN=trial -validity 30 2>/dev/null
"$tools/apksigner" sign --ks "$work/key.p12" --ks-pass pass:trial-only --out "$out" "$work/aligned.apk"
