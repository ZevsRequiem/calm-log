#!/usr/bin/env bash
# Builds android/out/CalmLog.apk from the web app (no Gradle needed).
set -euo pipefail
T=~/.local/share/android-build
export JAVA_HOME=$T/jdk PATH=$T/jdk/bin:$PATH
BT=$T/sdk/build-tools/34.0.0; JAR=$T/sdk/platforms/android-34/android.jar
cd "$(dirname "$0")"; rm -rf build out; mkdir -p build/res build/gen build/classes build/assets out
cp ../index.html ../manifest.webmanifest ../icon-192.png build/assets/
$BT/aapt2 compile --dir res -o build/res/
$BT/aapt2 link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml -A build/assets \
  --min-sdk-version 24 --target-sdk-version 34 --java build/gen build/res/*.flat
javac -source 8 -target 8 -nowarn -Xlint:-options -cp "$JAR" -d build/classes $(find src build/gen -name '*.java')
$BT/d8 --lib "$JAR" --min-api 24 --output build $(find build/classes -name '*.class')
(cd build && zip -qj base.apk classes.dex)
$BT/zipalign -f 4 build/base.apk build/aligned.apk
KS=$T/calmlog.keystore
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass calmlog -keypass calmlog -alias calmlog \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Calm Log" >/dev/null 2>&1
$BT/apksigner sign --ks "$KS" --ks-pass pass:calmlog --out out/CalmLog.apk build/aligned.apk
echo "Built: $(pwd)/out/CalmLog.apk ($(du -h out/CalmLog.apk | cut -f1))"
