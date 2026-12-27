#!/usr/bin/env bash
# Start one of this project's AVDs on a free port and wait until it has booted.
# Prints the serial to use with "adb -s". Stop it with: adb -s <serial> emu kill
# The same AVD can run several times. Every one starts empty, and nothing is kept when it stops.
# To test a restart of the phone, use: adb -s <serial> reboot
# Waits while VAW_MAX_EMULATORS (see scripts/env.sh) of this project are running.
# Usage: scripts/start-emulator.sh <avd name> [extra emulator options]
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
avd="${1:?Usage: $0 <avd name>}"; shift
[ -d "$ANDROID_AVD_HOME/$avd.avd" ] || { echo "No AVD named $avd in $ANDROID_AVD_HOME" >&2; exit 1; }
# Each one needs a few GB while it runs. The disk is not only for this project.
free_gb="$(df -Pk "$ANDROID_AVD_HOME" | awk 'NR == 2 { print int($4 / 1048576) }')"
[ "$free_gb" -ge 10 ] || { echo "Only $free_gb GB of the disk are free. Make some room first." >&2; exit 1; }
in_use() { lsof -nP -iTCP:"$1" -sTCP:LISTEN -t >/dev/null 2>&1; }
# Reserves the port with a folder, so that two starts at the same time do not take the same one.
# A start that was killed leaves its folder behind.
find "$ANDROID_AVD_HOME" -maxdepth 1 -type d -name 'port-*' -mmin +10 -exec rmdir {} +
port="" reserved=""
trap '[ -z "$reserved" ] || rmdir "$reserved" 2>/dev/null || true' EXIT
find_port() {
  local p running=0 free=()
  for p in $(seq "$VAW_EMULATOR_PORT_BASE" 2 5678); do
    if in_use "$p" || in_use $((p + 1)) || [ -d "$ANDROID_AVD_HOME/port-$p" ]; then running=$((running + 1)); else free+=("$p"); fi
  done
  [ "$running" -lt "$VAW_MAX_EMULATORS" ] || return 1
  for p in ${free[@]+"${free[@]}"}; do
    if mkdir "$ANDROID_AVD_HOME/port-$p" 2>/dev/null; then port="$p" reserved="$ANDROID_AVD_HOME/port-$p"; return 0; fi
  done
  return 1
}
find_port || echo "Waiting: enough emulators of this project are running." >&2
until [ -n "$port" ]; do sleep 5; find_port || true; done
log="$ANDROID_AVD_HOME/$avd-$port.log"
message="$(adb start-server 2>&1)" || { echo "The adb server did not start: $message" >&2; exit 1; }
nohup emulator -avd "$avd" -port "$port" -no-window -no-audio -no-boot-anim -gpu host -no-snapshot -read-only "$@" \
  >"$log" 2>&1 </dev/null &
pid=$!
# Half a minute on a quiet computer. While other programs use all processors, it can take many times as long.
for _ in $(seq 1 300); do
  if [ "$(adb -s "emulator-$port" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
    echo "emulator-$port"; exit 0
  fi
  kill -0 "$pid" 2>/dev/null || { echo "The emulator stopped. See $log" >&2; exit 1; }
  sleep 2
done
echo "The emulator did not boot within ten minutes. See $log" >&2
kill "$pid" 2>/dev/null || true
exit 1
