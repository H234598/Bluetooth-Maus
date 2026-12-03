#!/usr/bin/env bash
set -euo pipefail
work=${1:?Arbeitsverzeichnis angeben}
apk=${2:?APK-Zielpfad angeben}
sdk=${ANDROID_HOME:-"$HOME/.local/share/android-sdk"}
keystore=${BTMAUS_DEBUG_KEYSTORE:-"$HOME/.android/debug.keystore"}

# Resolve caller-supplied paths before entering the source directory.
for path_variable in work apk sdk keystore; do
    if [[ ${!path_variable} != /* ]]; then
        printf -v "$path_variable" '%s/%s' "$PWD" "${!path_variable}"
    fi
done
CDPATH='' cd -- "$(dirname -- "$0")"
tools="$sdk/build-tools/36.0.0"
platform="$sdk/platforms/android-36/android.jar"
output_dir=$(dirname -- "$apk")
check_destination() {
    local apk_path key_path work_path
    {
        IFS= read -r -d '' apk_path
        IFS= read -r -d '' key_path
        IFS= read -r -d '' work_path
    } < <(realpath --canonicalize-missing --zero -- "$apk" "$keystore" "$work")
    if [[ "$apk_path" == "$key_path" || "$apk" -ef "$keystore" ]]; then
        printf 'APK-Ziel und Signaturschlüssel müssen unterschiedliche Dateien sein: %s\n' "$apk" >&2
        exit 1
    elif [[ "$apk" == */ || -d "$apk" || "$work_path" == "$apk_path" || "$work_path" == "$apk_path/"* ]]; then
        printf 'APK-Ziel muss ein Dateipfad sein: %s\n' "$apk" >&2
        exit 1
    fi
}
check_destination

if [[ ! -f "$platform" || ! -r "$platform" ]]; then
    printf 'Android-SDK-Plattform android-36 fehlt oder ist nicht lesbar: %s\n' "$platform" >&2
    exit 1
fi
for tool in aapt2 d8 zipalign apksigner; do
    if [[ ! -f "$tools/$tool" || ! -x "$tools/$tool" ]]; then
        printf 'Android SDK Build Tools 36.0.0 fehlen oder sind unvollständig: %s\n' "$tools/$tool" >&2
        exit 1
    fi
done

mkdir -p -- "$work" "$output_dir"
check_destination
scratch=$(mktemp -d "$work"/build.XXXXXXXX)
temporary_dirs=("$scratch")
trap 'rm -rf -- "${temporary_dirs[@]}"' EXIT

mkdir "$scratch"/{classes,dex,tests}
javac --release 8 -d "$scratch/tests" src/main/java/de/teladi/btmaus/{Motion,HidReports}.java tests/{MotionCheck,HidReportsCheck}.java
java -ea -cp "$scratch/tests" de.teladi.btmaus.MotionCheck
java -ea -cp "$scratch/tests" de.teladi.btmaus.HidReportsCheck
"$tools/aapt2" compile --dir src/main/res -o "$scratch/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest src/main/AndroidManifest.xml --java "$scratch" \
    -o "$scratch/base.apk" "$scratch/resources.zip"
javac --release 8 -classpath "$platform" -d "$scratch/classes" \
    "$scratch/de/teladi/btmaus/R.java" src/main/java/de/teladi/btmaus/*.java tools/PublishApk.java
"$tools/d8" --min-api 23 --lib "$platform" --output "$scratch/dex" \
    "$scratch/classes/de/teladi/btmaus/"*.class
# ZIP records local time even when stripped of extended timestamps.
TZ=UTC touch -t 200001010000.00 "$scratch/dex/classes.dex"
TZ=UTC zip -qXj "$scratch/base.apk" "$scratch/dex/classes.dex"
"$tools/zipalign" -f 4 "$scratch/base.apk" "$scratch/aligned.apk"

# Put the verified file on the same filesystem as the output before renaming.
publish=$(mktemp -d "$output_dir"/.btmaus-apk.XXXXXXXX)
temporary_dirs+=("$publish")
if [[ ! -e "$keystore" ]]; then
    key_dir=$(dirname -- "$keystore")
    mkdir -p -- "$key_dir"
    key_staging=$(mktemp -d "$key_dir"/btmaus-key.XXXXXXXX)
    temporary_dirs+=("$key_staging")
    (
        umask 077
        keytool -genkeypair -keystore "$key_staging/debug.keystore" -storepass android -keypass android \
            -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10000
    )
    # Concurrent first builds share whichever complete key reaches the destination first.
    ln -- "$key_staging/debug.keystore" "$keystore" 2>/dev/null || test -f "$keystore"
fi

TZ=UTC "$tools/apksigner" sign --v4-signing-enabled false --ks "$keystore" \
    --ks-key-alias androiddebugkey --ks-pass pass:android --out "$publish/candidate.apk" "$scratch/aligned.apk"
"$tools/apksigner" verify --verbose "$publish/candidate.apk"
# Different paths may refer to a newly created keystore.
check_destination
java -cp "$scratch/classes" de.teladi.btmaus.build.PublishApk "$publish/candidate.apk" "$apk"
