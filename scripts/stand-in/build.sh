#!/bin/bash
# Builds the stand-in app with the SDK's own tools. Usage: build.sh out.apk
set -e
OUT=$(realpath -m "$1"); cd "$(dirname "$0")"
BT=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)
JAR=$(ls -d "$ANDROID_HOME"/platforms/android-3[4-9]/android.jar | sort -V | tail -1)
W=$(mktemp -d)
"$BT/aapt2" compile --dir res -o "$W/res.zip"
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml --java "$W/gen" -o "$W/app.apk" "$W/res.zip"
javac -source 17 -target 17 -nowarn -cp "$JAR" -d "$W/classes" $(find src "$W/gen" -name '*.java')
"$BT/d8" --min-api 34 --lib "$JAR" --output "$W" $(find "$W/classes" -name '*.class')
(cd "$W" && zip -q app.apk classes.dex)
"$BT/zipalign" -f 4 "$W/app.apk" "$W/aligned.apk"
keytool -genkeypair -keystore "$W/k.jks" -storepass standin -keypass standin -alias k -keyalg RSA -dname CN=stand-in -validity 30 2>/dev/null
"$BT/apksigner" sign --ks "$W/k.jks" --ks-pass pass:standin --out "$OUT" "$W/aligned.apk"
