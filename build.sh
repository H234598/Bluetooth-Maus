#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work=${1:?Arbeitsverzeichnis angeben}
apk=${2:?APK-Zielpfad angeben}
sdk=${ANDROID_HOME:-"$HOME/.local/share/android-sdk"}
tools="$sdk/build-tools/36.0.0"
platform="$sdk/platforms/android-36/android.jar"
mkdir -p "$work"/{classes,dex,tests} "$(dirname "$apk")"
javac --release 8 -d "$work/tests" src/main/java/de/teladi/btmaus/Motion.java tests/MotionCheck.java
java -ea -cp "$work/tests" de.teladi.btmaus.MotionCheck
javac --release 8 -classpath "$platform" -d "$work/classes" src/main/java/de/teladi/btmaus/*.java
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 23 --lib "$platform" --output "$work/dex" "$work/classes.jar"
"$tools/aapt2" link -I "$platform" --manifest src/main/AndroidManifest.xml -o "$work/base.apk"
zip -qj "$work/base.apk" "$work/dex/classes.dex"
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android --out "$apk" "$work/aligned.apk"
"$tools/apksigner" verify --verbose "$apk"
