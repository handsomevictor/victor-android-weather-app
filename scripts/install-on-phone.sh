#!/usr/bin/env bash
# Builds the trial version of the app and installs it on the phone that is connected with a cable.
#
# Usage: VAW_PHONE_APPROVED=yes scripts/install-on-phone.sh [serial]
#   The serial is only needed when several phones are connected. VAW_PHONE_APPROVED=yes confirms
#   that this script may use the connected phone now.
#
# No other script and no test talks to a phone: the adb server of this project may not
# open USB devices (scripts/sandbox.sh). This script uses a server of its own and stops it at the end.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
if [ "${VAW_PHONE_APPROVED:-}" != yes ]; then
  echo "This connects to a real phone. To confirm that: VAW_PHONE_APPROVED=yes scripts/install-on-phone.sh" >&2
  exit 3
fi
wanted="${1:-}"
apk=app/build/outputs/apk/benchmark/app-benchmark.apk

echo "Building. The first time takes several minutes."
./gradlew --quiet :app:assembleBenchmark

export ANDROID_ADB_SERVER_PORT=5138 VAW_USB=yes
trap 'adb kill-server >/dev/null 2>&1 || true' EXIT
adb start-server >/dev/null 2>&1

# Lines like "<serial> device". An emulator is never a phone.
phones() { adb devices | awk -v wanted="$wanted" 'NR > 1 && NF >= 2 && $1 !~ /^emulator-/ && (wanted == "" || $1 == wanted) { print $1, $2 }'; }

found=""
for ((second = 0; second < ${VAW_PHONE_WAIT:-60}; second++)); do
  found="$(phones)"
  case "$found" in
    *" device"*) break ;;
    *" unauthorized"*) [ "${asked:-}" ] || echo "Please unlock the phone and allow USB debugging there."; asked=yes ;;
  esac
  sleep 1
done

count="$(printf '%s\n' "$found" | grep -c ' device$' || true)"
if [ "$count" = 0 ]; then
  echo "No phone is ready. Is USB debugging on, and is the phone unlocked?" >&2
  echo "Another program, for example Android Studio, can hold the phone. Then close it, or copy this file to the phone and open it there:" >&2
  echo "  $PWD/$apk" >&2
  exit 1
fi
if [ "$count" -gt 1 ]; then
  echo "Several phones are connected. Add the serial of the right one:" >&2
  printf '%s\n' "$found" | awk '$2 == "device" { print "  VAW_PHONE_APPROVED=yes scripts/install-on-phone.sh " $1 }' >&2
  exit 2
fi

serial="$(printf '%s\n' "$found" | awk '$2 == "device" { print $1 }')"
echo "Installing."
adb -s "$serial" install -r "$apk"
echo "Done. The app is called Victor 天气, or Victor Weather."
