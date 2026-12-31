#!/usr/bin/env bash
# Every test: before a push and before a release. See docs/09-testing.md.
#   - all JVM tests, with many iterations for the property tests
#   - lint
#   - the instrumented tests in an emulator without Google, and those for the names of places also in one with Google
#   - the tests of the Python tools, of the secret scanner and of the release scripts
#   - a secret scan of the whole history
#   - the release build: signed with a new key, with its Baseline Profile, installed and started
# Independent parts run at the same time. The logs are in build/extensive/.
#
# Uses the emulator in ANDROID_SERIAL when that is set. Otherwise it starts the AVD
# "vaw_aosp" on a free port and stops it afterwards.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
export VAW_PROPERTY_ITERATIONS="${VAW_PROPERTY_ITERATIONS:-1000}"
logs=build/extensive
mkdir -p "$logs"

names=() pids=()
part() { # part <name> <command...>
  local name="$1"; shift
  "$@" >"$logs/$name.log" 2>&1 &
  names+=("$name"); pids+=("$!")
}

python_tools() {
  .toolchain/venv/bin/python -m unittest discover -s tools/tests -t tools
}

part secret-history scripts/scan-secrets.sh history
part secret-scanner python3 scripts/test_scan_secrets.py
part release-scripts python3 scripts/test_release_info.py
if [ -d tools/tests ]; then part python-tools python_tools; else echo "SKIP  python-tools, there are none yet"; fi

# Built once, before two parts need it.
./gradlew --quiet --console=plain :app:assembleDebug :app:assembleDebugAndroidTest
part jvm-tests-and-lint ./gradlew --console=plain --continue :app:testDebugUnitTest :app:lintDebug
part instrumented env VAW_APKS_READY=yes scripts/test-instrumented.sh

failed=0
for i in "${!names[@]}"; do
  if wait "${pids[$i]}"; then
    note=""; [ "${names[$i]}" != secret-history ] || note=" ($(tail -n 1 "$logs/secret-history.log"))"
    echo "PASS  ${names[$i]}$note"
  else
    echo "FAIL  ${names[$i]}, see $logs/${names[$i]}.log"; failed=1
  fi
done

# One after the other, because they need an emulator and the memory of the parts above.
# "vaw_aosp" has no service for the names of places. This one has the one of Google, and needs the internet for it.
if env -u ANDROID_SERIAL VAW_APKS_READY=yes VAW_AVD=vaw_google VAW_PLACE_SERVICE=yes scripts/test-instrumented.sh \
  io.github.handsomevictor.weather.location.PlaceNamesOnAndroidTest >"$logs/place-names-google.log" 2>&1; then
  echo "PASS  place-names-google"
else
  echo "FAIL  place-names-google, see $logs/place-names-google.log"; failed=1
fi

if scripts/check-release-build.sh >"$logs/release-build.log" 2>&1; then
  echo "PASS  release-build"
else
  echo "FAIL  release-build, see $logs/release-build.log"; failed=1
fi
exit "$failed"
