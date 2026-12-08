#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
: "${sdk:?Set ANDROID_SDK_ROOT to the Android SDK directory}"
: "${SIGNING_KEYSTORE:?Set SIGNING_KEYSTORE to a keystore}"
: "${SIGNING_KEY_ALIAS:?Set SIGNING_KEY_ALIAS to the signing key alias}"
: "${SIGNING_STORE_PASSWORD:?Set SIGNING_STORE_PASSWORD to the keystore password}"
platform="$sdk/platforms/android-35/android.jar"
build_tools="$sdk/build-tools/35.0.0"
if [[ ! -x "$build_tools/aapt2" ]]; then build_tools="$sdk/build-tools/android-15"; fi
java_bin="${JAVA_HOME:+$JAVA_HOME/bin/}"
out="$PWD/build"
rm -rf "$out"/{generated,classes,dex}
mkdir -p "$out"/{generated,classes,dex}
"$build_tools/aapt2" compile --dir src/main/res -o "$out/res.zip"
"$build_tools/aapt2" link -I "$platform" --manifest src/main/AndroidManifest.xml \
    --rename-manifest-package com.todoisland.mobile.github --custom-package com.todoisland.mobile \
    --java "$out/generated" -A src/main/assets -o "$out/resources.apk" "$out/res.zip"
mapfile -d '' sources < <(find src/main/java "$out/generated" -name '*.java' -print0)
"${java_bin}javac" --release 8 -classpath "$platform" -encoding UTF-8 -d "$out/classes" "${sources[@]}"
"${java_bin}jar" cf "$out/classes.jar" -C "$out/classes" .
"$build_tools/d8" --min-api 26 --lib "$platform" --output "$out/dex" "$out/classes.jar"
cp "$out/resources.apk" "$out/unsigned.apk"
(cd "$out/dex" && zip -q "$out/unsigned.apk" classes*.dex)
"$build_tools/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
"$build_tools/apksigner" sign --ks "$SIGNING_KEYSTORE" --ks-key-alias "$SIGNING_KEY_ALIAS" \
    --ks-pass env:SIGNING_STORE_PASSWORD --key-pass env:SIGNING_STORE_PASSWORD \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out "$out/TodoIsland-Android.apk" "$out/aligned.apk"
"$build_tools/apksigner" verify "$out/TodoIsland-Android.apk"
