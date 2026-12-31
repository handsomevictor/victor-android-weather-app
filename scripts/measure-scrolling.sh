#!/usr/bin/env bash
# Flicks the weather page and the chart, and measures how many frames came too late.
# Uses the "benchmark" build, because a debug build is several times slower. An emulator only gives a
# rough number, see docs/device-checklist.md for the real phone. The settings app of Android is measured
# before and after with the same movement. When it is too slow itself, the emulator had no time, and
# there is no result.
# Usage: ANDROID_SERIAL=<serial> scripts/measure-scrolling.sh
# Exit code: 0 passed, 1 failed, 2 no result (measure again when the computer is quiet)
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
serial="${ANDROID_SERIAL:?Set ANDROID_SERIAL to an emulator of this project}"
case "$serial" in emulator-56[4-7][0-9]) ;; *) echo "$serial is not an emulator of this project." >&2; exit 1 ;; esac
package=io.github.handsomevictor.weather.benchmark
limit=5
# In ms. So long a frame lasts on a screen with 120 Hz.
limit_work=8.3

# Without a daemon, because it would take time from the emulator after the build. "--stop" would also stop
# the builds in other working copies.
./gradlew --no-daemon --quiet --console=plain :app:assembleBenchmark
device() { adb -s "$serial" shell "$@" </dev/null; }
adb -s "$serial" install -r app/build/outputs/apk/benchmark/app-benchmark.apk >/dev/null
device pm grant "$package" android.permission.ACCESS_COARSE_LOCATION
# Without animations the numbers would be too good.
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  [ "$(device settings get global $scale)" = 0.0 ] || [ "$(device settings get global $scale)" = 0 ] || continue
  echo "$scale was 0. It is 1 now." >&2
  device settings put global "$scale" 1
done
# Compiled as on a phone that has used the app for a while.
device cmd package compile -f -m speed-profile "$package" >/dev/null
device am force-stop "$package"
device am start -W -n "$package/io.github.handsomevictor.weather.MainActivity" >/dev/null

shown() { device uiautomator dump /sdcard/page.xml >/dev/null 2>&1; device cat /sdcard/page.xml | grep -qE 'day forecast|天预报'; }
size="$(device wm size | tail -1 | grep -oE '[0-9]+x[0-9]+')"; width="${size%x*}"; height="${size#*x}"
drag() { device input swipe "$((width * $1 / 100))" "$((height * $2 / 100))" "$((width * $3 / 100))" "$((height * $4 / 100))" "$5"; }
for _ in $(seq 1 20); do shown && break; sleep 2; done
shown || { echo "The page has no weather. Is there a connection?" >&2; exit 1; }
sleep 2
# The chart is right below its title. An alert or a second line above moves both.
title="$(device cat /sdcard/page.xml | grep -oE 'text="(Next 8 hours|未来 8 小时)"[^>]*bounds="[^"]*"' | grep -oE '[0-9]+\]"$' | tr -dc 0-9)"
chart=$((${title:?The page has no chart.} * 100 / height + 8))
[ "$chart" -lt 85 ] || { echo "The chart is not on the screen." >&2; exit 1; }

frames="$(mktemp -d "$PWD/.toolchain/tmp/frames.XXXXXX")"
trap 'rm -rf "$frames"' EXIT
# Android only remembers the last 120 frames, so they are saved after every movement.
save() { device dumpsys gfxinfo "$1" framestats >>"$frames/all"; }
# Prints "<late frames> <all frames> <90th percentile of the work of the app for one frame, in ms>, and writes a line for people into the
# file "text". Only frames of a movement count, so those that closely follow another one. The clouds behind the page change about 30 times
# in one second, also when nobody touches it. An emulator calls these single frames late, and nobody can see that. On a screen with 60 Hz
# they come in every second frame, as after a late one. So three such gaps in a row are clouds. When a movement itself were that slow, too
# few frames would be left, and that is no success either. The first frames of a movement do not count as late for the same reason: an emulator needs longer than one frame for its picture, and is only in time again
# when a few of them are on their way. The work of the app counts in all frames: until it hands the frame to the graphics chip,
# without the time in which it waits for the frame before.
frames() {
  tr -d '\r' <"$frames/all" | awk -F, '
    /^Flags,/ { for (i = 1; i <= NF; i++) at[$i] = i; next }
    /^[0-9]+,/ && NF > 15 && $1 == 0 && !seen[$at["IntendedVsync"]]++ {
      # Android 14 has the names of these two columns the wrong way round. The interval is much smaller than any time.
      interval = $at["FrameInterval"] < $at["FrameStartTime"] ? $at["FrameInterval"] : $at["FrameStartTime"]
      printf "%.0f %d %.0f %.3f %.3f\n", $at["IntendedVsync"], ($at["FrameCompleted"] > $at["FrameDeadline"]), interval,
        ($at["FrameCompleted"] - $at["IntendedVsync"]) / 1e6, ($at["SyncQueued"] - $at["HandleInputStart"] + $at["SwapBuffers"] - $at["SyncStart"]) / 1e6
    }' | sort -n | awk '
    { time[NR] = $1; late[NR] = $2; whole[NR] = $4; own[NR] = $5; gap[NR] = NR == 1 ? 99 : ($1 - time[NR - 1]) / $3 }
    END {
      for (i = 1; i <= NR; i++) {
        row = gap[i] >= 1.5 && gap[i] < 2.5 ? row + 1 : 0
        if (row >= 3) clouds[i] = clouds[i - 1] = clouds[i - 2] = 1
      }
      for (i = 1; i <= NR; i++) {
        if (gap[i] >= 2.5 || clouds[i]) number = 0
        if (++number > 1) print late[i], (number > 6), whole[i], own[i]
      }
    }' >"$frames/moving"
  part() { sort -n -k "$1,$1" "$frames/moving" | awk -v part="$2" -v at="$1" '{ value[NR] = $at } END { printf "%.1f", value[int((NR - 1) * part / 100) + 1] }'; }
  echo "Whole frame: $(part 3 50) ms, 90 % below $(part 3 90) ms. Work of the app: $(part 4 50) ms, 90 % below $(part 4 90) ms." >"$frames/text"
  echo "$(awk '$2 { all++; late += $1 } END { print late + 0, all + 0 }' "$frames/moving") $(part 4 90)"
}
# A flick of a thumb, then the page moves on by itself. A longer way back would pull at the top of the
# page and start a refresh.
up_and_down() { for _ in $(seq 12); do drag 50 62 50 41 150; sleep 1; save "$1"; drag 50 41 50 62 150; sleep 1; save "$1"; done; }
left_and_right() { for _ in $(seq 12); do drag 80 "$chart" 35 "$chart" 150; sleep 1; save "$1"; drag 35 "$chart" 80 "$chart" 150; sleep 1; save "$1"; done; }
result=0
rate=0
work=0
measure() { # <name> <package> <movement>
  local late all
  device dumpsys gfxinfo "$2" reset >/dev/null
  : >"$frames/all"
  "$3" "$2"
  read -r late all work <<<"$(frames)"
  rate="$(awk "BEGIN { printf \"%.1f\", 100 * $late / ($all ? $all : 1) }")"
  echo "$1: $late of $all frames were late ($rate %). $(cat "$frames/text")"
  [ "$all" -ge 400 ] || { echo "Too few frames to say anything." >&2; rate=100; }
}
is_late() { awk "BEGIN { exit !($rate >= $limit) }"; }
is_slow() { awk "BEGIN { exit !($work >= $limit_work) }"; }

noise=0
compare() { # What this emulator can do at all at the moment.
  device am start -W -n com.android.settings/.Settings >/dev/null
  sleep 3
  measure "Android settings, for comparison" com.android.settings up_and_down
  if is_late || is_slow; then noise=1; fi
  device am force-stop com.android.settings
}

sleep 5
compare
device am start -W -n "$package/io.github.handsomevictor.weather.MainActivity" >/dev/null
sleep 3
measure "Page" "$package" up_and_down
if is_late || is_slow; then result=1; fi
# The page does not end where it began, and the chart has to be on the screen.
device am force-stop "$package"
device am start -W -n "$package/io.github.handsomevictor.weather.MainActivity" >/dev/null
sleep 4
measure "Chart" "$package" left_and_right
if is_late || is_slow; then result=1; fi
compare
if [ "$result" = 0 ]; then
  echo "Passed: less than $limit % late, and the app works less than $limit_work ms for 90 % of the frames."
elif [ "$noise" = 1 ]; then
  echo "No result: the settings app was over the limits too, so the emulator is too slow at the moment." >&2
  exit 2
else
  echo "FAILED: the limits are $limit % and $limit_work ms." >&2
  exit 1
fi
