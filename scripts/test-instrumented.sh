#!/usr/bin/env bash
# Builds, installs and runs the instrumented tests on one emulator of this project.
# Fails when a test fails, and also when not every @Test in the code has run.
# Uses the emulator in ANDROID_SERIAL when that is set. Otherwise it starts the AVD in VAW_AVD ("vaw_aosp") and stops it afterwards.
# VAW_PLACE_SERVICE=yes says that this phone must have a service for the names of places.
# Usage: scripts/test-instrumented.sh [class or package, fully qualified]
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh

own_emulator=""
stop_emulator() { [ -z "$own_emulator" ] || adb -s "$own_emulator" emu kill >/dev/null 2>&1 || true; }
trap stop_emulator EXIT
serial="${ANDROID_SERIAL:-}"
if [ -z "$serial" ]; then
  serial="$(scripts/start-emulator.sh "${VAW_AVD:-vaw_aosp}" | tail -1)"
  own_emulator="$serial"
fi
case "$serial" in emulator-56[4-7][0-9]) ;; *) echo "$serial is not an emulator of this project." >&2; exit 1 ;; esac

[ "${VAW_APKS_READY:-}" = yes ] || ./gradlew --quiet --console=plain :app:assembleDebug :app:assembleDebugAndroidTest
adb -s "$serial" install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s "$serial" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

args=()
if [ $# -gt 0 ]; then
  case "${1##*.}" in [A-Z]*) args=(-e class "$1") ;; *) args=(-e package "$1") ;; esac
fi
[ -z "${VAW_PLACE_SERVICE:-}" ] || args+=(-e placeService "$VAW_PLACE_SERVICE")
out="$(adb -s "$serial" shell am instrument -w ${args[@]+"${args[@]}"} \
  io.github.handsomevictor.weather.debug.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')"
echo "$out"
ran="$(sed -nE 's/^OK \(([0-9]+) tests?\)$/\1/p' <<<"$out")"
[ -n "$ran" ] || { echo "FAILED" >&2; exit 1; }
if [ $# -eq 0 ]; then
  expected="$(grep -rhE '^\s*@Test\b' app/src/androidTest | wc -l | tr -d ' ')"
  [ "$ran" = "$expected" ] || { echo "FAILED: $ran tests ran, but the code has $expected." >&2; exit 1; }
fi
