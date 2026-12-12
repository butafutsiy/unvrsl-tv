#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${UNVRSL_KEYSTORE:?Set persistent keystore path (never commit it)}"
: "${UNVRSL_STORE_PASSWORD:?Set store password}"
: "${UNVRSL_KEY_ALIAS:?Set key alias}"
: "${UNVRSL_KEY_PASSWORD:?Set key password}"
: "${ANDROID_HOME:?Android SDK is required}"
test -r "$UNVRSL_KEYSTORE"
bash tests/check.sh
gradle --no-daemon assembleRelease testDebugUnitTest lintRelease
apk=app/build/outputs/apk/release/app-release.apk
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs "$apk"
mkdir -p dist
code=$(sed -nE 's/.*versionCode ([0-9]+);.*/\1/p' app/build.gradle)
cp "$apk" "dist/UNVRSL-TV-$code.apk"
sha256sum "dist/UNVRSL-TV-$code.apk"
