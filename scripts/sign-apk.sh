#!/usr/bin/env bash
# Signs a release APK, and writes its checksum beside it. The app compares both before it updates itself.
# The Gradle build never gets the key, because its plugins and libraries are the code of many other people.
#
# Needs ANDROID_HOME, and the key in these variables: RELEASE_KEYSTORE_FILE, RELEASE_KEYSTORE_PASSWORD, RELEASE_KEY_ALIAS and
# RELEASE_KEY_PASSWORD. docs/release-setup.md says where they come from. Nothing of it is printed or saved.
# Usage: scripts/sign-apk.sh <unsigned.apk> <signed.apk>
set -euo pipefail
[ $# = 2 ] || { echo "Usage: $0 <unsigned.apk> <signed.apk>" >&2; exit 2; }
for name in ANDROID_HOME RELEASE_KEYSTORE_FILE RELEASE_KEYSTORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD; do
  [ -n "${!name:-}" ] || { echo "$name is empty. See docs/release-setup.md" >&2; exit 1; }
done
[ -s "$RELEASE_KEYSTORE_FILE" ] || { echo "The file in RELEASE_KEYSTORE_FILE is empty or missing. See docs/release-setup.md" >&2; exit 1; }
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
version="$(sed -nE 's/^ *buildToolsVersion = "(.+)"$/\1/p' "$here/../app/build.gradle.kts")"
apksigner="$ANDROID_HOME/build-tools/$version/apksigner"

"$apksigner" sign --ks "$RELEASE_KEYSTORE_FILE" --ks-pass env:RELEASE_KEYSTORE_PASSWORD \
  --ks-key-alias "$RELEASE_KEY_ALIAS" --key-pass env:RELEASE_KEY_PASSWORD --v4-signing-enabled false --in "$1" --out "$2"
# The certificate is public. It is the same for every release.
"$apksigner" verify --print-certs "$2" | grep "certificate SHA-256"
cd "$(dirname "$2")"
if command -v sha256sum >/dev/null; then sum=(sha256sum); else sum=(shasum -a 256); fi
"${sum[@]}" "$(basename "$2")" | tee "$(basename "$2").sha256"
