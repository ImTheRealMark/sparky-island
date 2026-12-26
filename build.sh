#!/usr/bin/env bash
set -euo pipefail

# Portable build script for Sparky Island.
# Requirements: JDK 17+, Android SDK platform android-35, build-tools 35.0.0.
# Set ANDROID_HOME or ANDROID_SDK_ROOT if the SDK is not in a standard place.
# Set JAVA_HOME if javac/java/keytool are not already on PATH.

cd "$(dirname "$0")"

if [ -n "${JAVA_HOME:-}" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
fi

ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$ANDROID_HOME" ]; then
  for candidate in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" "/opt/android-sdk" "/usr/lib/android-sdk"; do
    if [ -d "$candidate" ]; then
      ANDROID_HOME="$candidate"
      break
    fi
  done
fi

if [ -z "$ANDROID_HOME" ] || [ ! -d "$ANDROID_HOME" ]; then
  echo "Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT." >&2
  exit 1
fi

ANDROID_PLATFORM="${ANDROID_PLATFORM:-android-35}"
ANDROID_BUILD_TOOLS="${ANDROID_BUILD_TOOLS:-35.0.0}"
BUILD_TOOLS_DIR="$ANDROID_HOME/build-tools/$ANDROID_BUILD_TOOLS"
ANDROID_JAR="$ANDROID_HOME/platforms/$ANDROID_PLATFORM/android.jar"

if [ ! -f "$ANDROID_JAR" ]; then
  echo "Missing $ANDROID_JAR" >&2
  echo "Install platform $ANDROID_PLATFORM or set ANDROID_PLATFORM." >&2
  exit 1
fi

if [ ! -d "$BUILD_TOOLS_DIR" ]; then
  echo "Missing build-tools $ANDROID_BUILD_TOOLS under $ANDROID_HOME/build-tools" >&2
  echo "Install it or set ANDROID_BUILD_TOOLS." >&2
  exit 1
fi

export PATH="$BUILD_TOOLS_DIR:$ANDROID_HOME/platform-tools:$PATH"

rm -rf build
mkdir -p build/classes build/dex build/compiled build/gen build/test-classes

# Pure logic tests first.
javac -encoding UTF-8 -d build/test-classes src/com/sparky/island/Logic.java tests/LogicTest.java
java -cp build/test-classes LogicTest

aapt2 compile --dir res -o build/compiled/res.zip
aapt2 link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --java build/gen build/compiled/res.zip \
  --min-sdk-version 26 --target-sdk-version 35 --version-code 10 --version-name 1.9

javac -encoding UTF-8 -source 17 -target 17 \
  -classpath "$ANDROID_JAR" \
  -d build/classes $(find src build/gen -name '*.java')

d8 --lib "$ANDROID_JAR" --output build/dex \
  $(find build/classes -name '*.class')

(cd build/dex && zip -q ../unsigned.apk classes.dex)
zipalign -f 4 build/unsigned.apk build/aligned.apk

# Sign with a supplied keystore, or a local debug keystore under build/.
# Never commit a keystore or passwords.
KEYSTORE="${KEYSTORE:-build/debug.keystore}"
KEYSTORE_PASSWORD="${KEYSTORE_PASSWORD:-android}"
KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"
KEY_PASSWORD="${KEY_PASSWORD:-$KEYSTORE_PASSWORD}"

if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KEYSTORE_PASSWORD" -keypass "$KEY_PASSWORD" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi

apksigner sign --ks "$KEYSTORE" --ks-pass "pass:$KEYSTORE_PASSWORD" --key-pass "pass:$KEY_PASSWORD" \
  --out build/sparky-island.apk build/aligned.apk
apksigner verify --verbose build/sparky-island.apk

echo "Built build/sparky-island.apk"
sha256sum build/sparky-island.apk 2>/dev/null || shasum -a 256 build/sparky-island.apk
ls -lh build/sparky-island.apk
