#!/usr/bin/env bash
set -euo pipefail

repo=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
work=${1:?Arbeitsverzeichnis angeben}
mkdir -p -- "$work"
work=$(CDPATH='' cd -- "$work" && pwd)
scratch=$(mktemp -d "$work"/apk-output-check.XXXXXXXX)
trap 'rm -rf -- "$scratch"' EXIT

expect_failure() {
    local message=$1
    shift
    if "$@" > "$scratch/error.log" 2>&1 || ! grep -Fq -- "$message" "$scratch/error.log"; then
        cat "$scratch/error.log" >&2
        printf 'Erwarteter Fehler blieb aus: %s\n' "$message" >&2
        exit 1
    fi
}

build() {
    ANDROID_HOME="$scratch/missing-sdk" BTMAUS_DEBUG_KEYSTORE="$scratch/signing.keystore" "$repo/build.sh" "$@"
}

directory_error='APK-Ziel muss ein Dateipfad sein:'
directory="$scratch/target-directory"
mkdir -- "$directory"
mkdir -- "$scratch/alternate"
expect_failure "$directory_error" build "$scratch/work" "$directory"
expect_failure "$directory_error" build "$scratch/work.apk" "$scratch/work.apk"
expect_failure "$directory_error" build "$scratch/nested.apk/work" "$scratch/nested.apk"
expect_failure "$directory_error" build "$scratch/alternate/../nested.apk/work" "$scratch/nested.apk"
expect_failure "$directory_error" build "$scratch/work" "$scratch/trailing.apk/"
test ! -e "$scratch/work.apk"
test ! -e "$scratch/nested.apk"
test ! -e "$scratch/trailing.apk"

key_error='APK-Ziel und Signaturschlüssel müssen unterschiedliche Dateien sein:'
key="$scratch/signing.keystore"
expect_failure "$key_error" build "$scratch/work" "$key"
expect_failure "$key_error" build "$scratch/work" "$scratch/./signing.keystore"
expect_failure "$key_error" build "$scratch/work" "$scratch/alternate/../signing.keystore"
ln -s -- "$scratch" "$scratch/signing-parent"
expect_failure "$key_error" build "$scratch/work" "$scratch/signing-parent/signing.keystore"
ln -s -- signing.keystore "$scratch/dangling.apk"
expect_failure "$key_error" build "$scratch/work" "$scratch/dangling.apk"
test ! -e "$key"
test -L "$scratch/dangling.apk"
printf 'Testschlüssel\n' > "$key"
cp -- "$key" "$scratch/key-reference"
ln -- "$key" "$scratch/hardlink.apk"
ln -s -- "$key" "$scratch/symlink.apk"
expect_failure "$key_error" build "$scratch/work" "$scratch/hardlink.apk"
expect_failure "$key_error" build "$scratch/work" "$scratch/symlink.apk"
cmp -- "$scratch/key-reference" "$key"
test "$scratch/hardlink.apk" -ef "$key"
test -L "$scratch/symlink.apk"

javac --release 8 -d "$scratch/classes" "$repo/tools/PublishApk.java"
publish=(java -cp "$scratch/classes" de.teladi.btmaus.build.PublishApk)
candidate="$scratch/candidate.apk"
output="$scratch/My APK.apk"
printf 'Verzeichnisinhalt\n' > "$directory/candidate.apk"
cp -- "$directory/candidate.apk" "$scratch/directory-reference"
printf 'Neue Ausgabe\n' > "$candidate"
cp -- "$candidate" "$scratch/output-reference"
expect_failure 'APK konnte nicht am Zielpfad abgelegt werden:' "${publish[@]}" "$candidate" "$directory"
cmp -- "$candidate" "$scratch/output-reference"
cmp -- "$scratch/directory-reference" "$directory/candidate.apk"

printf 'Alte Ausgabe\n' > "$output"
"${publish[@]}" "$candidate" "$output"
test ! -e "$candidate"
cmp -- "$scratch/output-reference" "$output"
printf 'APK-Zielpfad und Signaturschlüssel geprüft.\n'
