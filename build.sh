#!/bin/bash
# Build Beerus Local Filter from source.
# Requires: JDK 17 and Android SDK (build-tools 34.0.0, platform android-34).
# Set ANDROID_HOME (or ANDROID_SDK_ROOT). Optionally set JAVA_HOME.
# Signing: set KEYSTORE, KEYSTORE_PASS and KEY_PASS to sign with your own key.
# Without them the script produces an unsigned APK in build/.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -n "$SDK" ] || { echo "Set ANDROID_HOME to your Android SDK path"; exit 1; }
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
rm -rf build && mkdir -p build/classes build/dex build/test-classes build/gen
javac -encoding UTF-8 -d build/test-classes \
  src/com/beerus/localfilter/DnsLogic.java \
  src/com/beerus/localfilter/Blocklists.java \
  src/com/beerus/localfilter/QueryLog.java \
  src/com/beerus/localfilter/UiPrefs.java \
  test/DnsLogicTest.java
java -cp build/test-classes DnsLogicTest
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --min-sdk-version 24 --target-sdk-version 34 \
  -R build/res.zip --auto-add-overlay --java build/gen
javac -encoding UTF-8 -source 17 -target 17 -cp "$ANDROID_JAR" -d build/classes \
  $(find src -name '*.java') $(find build/gen -name '*.java')
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -p -f 4 build/unsigned.apk build/aligned.apk
if [ -n "${KEYSTORE:-}" ]; then
  "$BT/apksigner" sign --ks "$KEYSTORE" \
    --ks-pass "pass:${KEYSTORE_PASS:-}" --key-pass "pass:${KEY_PASS:-}" \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out beerus-local-filter.apk build/aligned.apk
  echo "BUILT beerus-local-filter.apk (signed with your key)"
else
  cp build/aligned.apk beerus-local-filter-unsigned.apk
  echo "BUILT beerus-local-filter-unsigned.apk (unsigned; set KEYSTORE to sign)"
fi
