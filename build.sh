#!/usr/bin/env bash
# Builds and signs GitStore.apk with the Android SDK tools only (build-tools and platform 36).
# Variables: ANDROID_HOME, KEYSTORE (keep this file: updates need the same key), KEYPASS
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?}" "${KEYSTORE:?}" "${KEYPASS:?}"; export KEYPASS
BT="$ANDROID_HOME/build-tools/35.0.1"; [ -d "$BT" ] || BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
JAR="$ANDROID_HOME/platforms/android-36/android.jar"
rm -rf out/apk GitStore.apk; mkdir -p out/apk/{gen,classes,dex}
"$BT/aapt2" compile --dir res -o out/apk/res.zip
"$BT/aapt2" link out/apk/res.zip -o out/apk/base.apk -I "$JAR" --manifest AndroidManifest.xml --java out/apk/gen
javac -encoding UTF-8 -nowarn -Xlint:-options -source 17 -target 17 -classpath "$JAR" -d out/apk/classes $(find src out/apk/gen -name '*.java')
"$BT/d8" --release --min-api 31 --lib "$JAR" --output out/apk/dex $(find out/apk/classes -name '*.class')
(cd out/apk/dex && zip -q ../base.apk classes.dex)
"$BT/zipalign" -f -p 4 out/apk/base.apk out/apk/aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEYPASS --out GitStore.apk out/apk/aligned.apk
"$BT/apksigner" verify --print-certs GitStore.apk
