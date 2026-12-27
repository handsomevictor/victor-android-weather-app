#!/usr/bin/env bash
# Makes an AVD like a new phone: no apps of this project and no changed settings. Everything that start-emulator.sh starts
# begins with what this leaves behind.
# Usage: scripts/reset-avd.sh <avd name>
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
avd="${1:?Usage: $0 <avd name>}"
[ -d "$ANDROID_AVD_HOME/$avd.avd" ] || { echo "No AVD named $avd in $ANDROID_AVD_HOME" >&2; exit 1; }
# A running one reads from the files that are written here.
if pgrep -f -- "-avd $avd " >/dev/null; then echo "$avd is running. Stop it first." >&2; exit 1; fi
port=5678 serial=emulator-5678
if lsof -nP -iTCP:"$port" -sTCP:LISTEN -t >/dev/null 2>&1; then echo "Port $port is in use." >&2; exit 1; fi
adb start-server >/dev/null 2>&1
log="$ANDROID_AVD_HOME/$avd-reset.log"
nohup emulator -avd "$avd" -port "$port" -no-window -no-audio -no-boot-anim -gpu host -no-snapshot -wipe-data >"$log" 2>&1 </dev/null &
pid=$!
for _ in $(seq 1 300); do
  [ "$(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  kill -0 "$pid" 2>/dev/null || { echo "The emulator stopped. See $log" >&2; exit 1; }
  sleep 2
done
# The first start goes on to prepare the apps of the system for a while.
sleep 60
adb -s "$serial" shell cmd package list packages io.github.handsomevictor </dev/null | grep . && { echo "The app is still there." >&2; exit 1; }
echo "animator_duration_scale: $(adb -s "$serial" shell settings get global animator_duration_scale </dev/null)"
# Switched off like a phone, so that everything is written.
adb -s "$serial" shell reboot -p </dev/null || true
for _ in $(seq 1 60); do kill -0 "$pid" 2>/dev/null || { echo "$avd is like new."; exit 0; }; sleep 1; done
adb -s "$serial" emu kill </dev/null || true
wait "$pid" || true
echo "$avd is like new. It did not switch itself off in time."
