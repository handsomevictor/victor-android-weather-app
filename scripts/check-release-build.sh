#!/usr/bin/env bash
# Shows that a signed release can be made and that it runs: makes a key for this one test, builds and signs the release APK,
# checks it, installs it on an emulator, starts it and looks for a crash.
# The key and its password are in .toolchain/tmp and in the memory only while this runs. They are never printed.
# Uses the emulator in ANDROID_SERIAL when that is set. Otherwise it starts "vaw_aosp" and stops it afterwards.
# Usage: scripts/check-release-build.sh [--keep]     --keep leaves the app on the emulator
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
app=io.github.handsomevictor.weather
keep="${1:-}"

work="$(mktemp -d "$VAW_TOOLCHAIN/tmp/release-check.XXXXXX")"
own_emulator="" installed=""
clean() {
  rm -rf "$work"
  # It has the key of this test, so no other build could replace it.
  if [ -n "$installed" ] && [ "$keep" != --keep ]; then adb -s "$serial" uninstall "$app" >/dev/null 2>&1 || true; fi
  [ -z "$own_emulator" ] || adb -s "$own_emulator" emu kill >/dev/null 2>&1 || true
}
trap clean EXIT
fail() { echo "FAILED: $*" >&2; exit 1; }

version="$(sed -nE 's/^ *versionName = "(.+)"$/\1/p' app/build.gradle.kts)"
code="$(sed -nE 's/^ *versionCode = ([0-9]+)$/\1/p' app/build.gradle.kts)"
tools="$ANDROID_HOME/build-tools/$(sed -nE 's/^ *buildToolsVersion = "(.+)"$/\1/p' app/build.gradle.kts)"

echo "== Build version $version ($code)"
[ "${VAW_APKS_READY:-}" = yes ] || ./gradlew --quiet --console=plain :app:assembleRelease
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
! "$tools/apksigner" verify "$unsigned" >/dev/null 2>&1 || fail "The build itself has signed the APK. With which key?"

echo "== Sign it with a new key"
RELEASE_KEYSTORE_PASSWORD="$(openssl rand -hex 24)"
export RELEASE_KEYSTORE_PASSWORD RELEASE_KEY_PASSWORD="$RELEASE_KEYSTORE_PASSWORD" RELEASE_KEY_ALIAS=check RELEASE_KEYSTORE_FILE="$work/key"
keytool -genkeypair -keystore "$RELEASE_KEYSTORE_FILE" -storetype PKCS12 -storepass:env RELEASE_KEYSTORE_PASSWORD \
  -alias "$RELEASE_KEY_ALIAS" -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Release check" 2>/dev/null
apk="$work/weather-v$version.apk"
scripts/sign-apk.sh "$unsigned" "$apk"

echo "== Check the file"
certificate="$(keytool -exportcert -keystore "$RELEASE_KEYSTORE_FILE" -storepass:env RELEASE_KEYSTORE_PASSWORD -alias "$RELEASE_KEY_ALIAS" \
  2>/dev/null | shasum -a 256 | cut -d' ' -f1)"
"$tools/apksigner" verify --print-certs "$apk" | grep -q "certificate SHA-256 digest: $certificate" || fail "Another certificate"
(cd "$work" && shasum -a 256 -c "$(basename "$apk").sha256" >/dev/null) || fail "The checksum file is wrong"
"$tools/zipalign" -c -P 16 4 "$apk" || fail "Not aligned for pages of 16 KB"
badging="$("$tools/aapt2" dump badging "$apk")"
grep -q "^package: name='$app' versionCode='$code' versionName='$version'" <<<"$badging" || fail "Another app or version"
! grep -q "application-debuggable" <<<"$badging" || fail "It can be debugged"
# The code that Android compiles in advance. A few methods look like ours, because R8 merges equal ones.
unzip -q "$apk" 'assets/dexopt/*' -d "$work" || fail "There is no Baseline Profile"
"$ANDROID_HOME/cmdline-tools/latest/bin/profgen" dumpProfile --profile "$work/assets/dexopt/baseline.prof" --apk "$apk" \
  --map app/build/outputs/mapping/release/mapping.txt --output "$work/profile.txt" 2>/dev/null
own="$(grep -c "io/github/handsomevictor/weather" "$work/profile.txt")" || true
[ "$own" -ge 500 ] || fail "The Baseline Profile has only $own methods and classes of this app. See scripts/make-profiles.sh"
echo "$(($(wc -c <"$apk") / 1024)) KB, $own methods and classes of this app are in the Baseline Profile"

echo "== Install and start it"
serial="${ANDROID_SERIAL:-}"
if [ -z "$serial" ]; then
  serial="$(scripts/start-emulator.sh vaw_aosp | tail -1)"
  own_emulator="$serial"
fi
case "$serial" in emulator-56[4-7][0-9]) ;; *) fail "$serial is not an emulator of this project" ;; esac
adb -s "$serial" uninstall "$app" >/dev/null 2>&1 || true
adb -s "$serial" install "$apk"
installed=yes
adb -s "$serial" logcat -c
adb -s "$serial" shell am start -W -n "$app/.MainActivity" | grep -E "Status|TotalTime"
sleep 8
adb -s "$serial" logcat -d -b crash,main AndroidRuntime:E '*:S' | grep -A 30 "FATAL EXCEPTION" && fail "It crashed"
adb -s "$serial" shell pidof "$app" >/dev/null || fail "It is not running any more"
adb -s "$serial" shell dumpsys activity activities | grep -q "ResumedActivity.*$app/.MainActivity" || fail "Its page is not on the screen"
echo "OK: version $version is signed, installed and running."
