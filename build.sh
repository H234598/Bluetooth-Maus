#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work=${1:?Arbeitsverzeichnis angeben}
apk=${2:?APK-Zielpfad angeben}
sdk=${ANDROID_HOME:-"$HOME/.local/share/android-sdk"}
tools="$sdk/build-tools/36.0.0"
platform="$sdk/platforms/android-36/android.jar"
keystore=${BTMAUS_DEBUG_KEYSTORE:-"$HOME/.android/debug.keystore"}
if [[ ! -e "$keystore" ]]; then
    mkdir -p "$(dirname "$keystore")"
    keytool -genkeypair -keystore "$keystore" -storepass android -keypass android \
        -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10000
fi
mkdir -p "$work" "$(dirname "$apk")"
scratch=$(mktemp -d "$work"/build.XXXXXXXX)
trap 'rm -rf -- "$scratch"' EXIT
mkdir "$scratch"/{classes,dex,tests}
javac --release 8 -d "$scratch/tests" src/main/java/de/teladi/btmaus/{Motion,HidReports}.java tests/{MotionCheck,HidReportsCheck}.java
java -ea -cp "$scratch/tests" de.teladi.btmaus.MotionCheck
java -ea -cp "$scratch/tests" de.teladi.btmaus.HidReportsCheck
"$tools/aapt2" compile --dir src/main/res -o "$scratch/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest src/main/AndroidManifest.xml --java "$scratch" \
    -o "$scratch/base.apk" "$scratch/resources.zip"
javac --release 8 -classpath "$platform" -d "$scratch/classes" \
    "$scratch/de/teladi/btmaus/R.java" src/main/java/de/teladi/btmaus/*.java
jar cf "$scratch/classes.jar" -C "$scratch/classes" .
"$tools/d8" --min-api 23 --lib "$platform" --output "$scratch/dex" "$scratch/classes.jar"
zip -qj "$scratch/base.apk" "$scratch/dex/classes.dex"
"$tools/zipalign" -f 4 "$scratch/base.apk" "$scratch/aligned.apk"
"$tools/apksigner" sign --ks "$keystore" --ks-key-alias androiddebugkey --ks-pass pass:android --out "$apk" "$scratch/aligned.apk"
"$tools/apksigner" verify --verbose "$apk"
