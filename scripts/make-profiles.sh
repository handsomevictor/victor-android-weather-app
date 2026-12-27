#!/usr/bin/env bash
# Makes the Baseline Profile and the Startup Profile again: uses the app on an emulator and writes down which code ran.
# Both files belong into git: app/src/release/generated/baselineProfiles. Every release build packs them into the APK.
# Run this when the pages that the user sees first have changed. What is used is in baselineprofile/.../ProfileGenerator.kt.
# It needs a connection, because the pages show the real weather.
# Uses the emulator in ANDROID_SERIAL when that is set. Otherwise it starts "vaw_aosp" and stops it afterwards.
# Usage: scripts/make-profiles.sh
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
app=io.github.handsomevictor.weather
tests="$app.profiles"
profiles=app/src/release/generated/baselineProfiles

own_emulator="" mover="" work=""
clean() {
  [ -z "$mover" ] || kill "$mover" 2>/dev/null || true
  [ -z "$own_emulator" ] || adb -s "$own_emulator" emu kill >/dev/null 2>&1 || true
  [ -z "$work" ] || rm -rf "$work"
}
trap clean EXIT
serial="${ANDROID_SERIAL:-}"
if [ -z "$serial" ]; then
  serial="$(scripts/start-emulator.sh vaw_aosp | tail -1)"
  own_emulator="$serial"
fi
case "$serial" in emulator-56[4-7][0-9]) ;; *) echo "$serial is not an emulator of this project." >&2; exit 1 ;; esac

# Not the task generateReleaseBaselineProfile of the plugin: it asks the default adb server, see app/build.gradle.kts.
[ "${VAW_APKS_READY:-}" = yes ] ||
  ./gradlew --quiet --console=plain :app:assembleNonMinifiedRelease :baselineprofile:assembleNonMinifiedRelease
for package in "$app" "$tests"; do adb -s "$serial" uninstall "$package" >/dev/null 2>&1 || true; done
adb -s "$serial" install app/build/outputs/apk/nonMinifiedRelease/app-nonMinifiedRelease.apk
adb -s "$serial" install -t baselineprofile/build/outputs/apk/nonMinifiedRelease/baselineprofile-nonMinifiedRelease.apk

# The emulator forgets a position that is not repeated. This one is the Eiffel Tower.
while adb -s "$serial" emu geo fix 2.2945 48.8584 >/dev/null 2>&1; do sleep 2; done &
mover=$!
output="/sdcard/Android/media/$tests/profiles"
adb -s "$serial" shell am instrument -w -e androidx.benchmark.enabledRules BaselineProfile \
  -e androidx.benchmark.targetPackageName "$app" -e additionalTestOutputDir "$output" \
  "$tests/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee "$VAW_TOOLCHAIN/tmp/profiles.log"
grep -q '^OK (2 tests)$' "$VAW_TOOLCHAIN/tmp/profiles.log" || { echo "FAILED. The files in git are as they were." >&2; exit 1; }

work="$(mktemp -d "$VAW_TOOLCHAIN/tmp/profiles.XXXXXX")"
adb -s "$serial" pull "$output" "$work" >/dev/null
for package in "$app" "$tests"; do adb -s "$serial" uninstall "$package" >/dev/null 2>&1 || true; done
python3 - "$work" "$profiles" <<'END'
"""One file for each kind of profile. A line is a class (L...) or a method with letters in front: hot, startup, after the startup."""
import pathlib
import re
import sys

source, target = map(pathlib.Path, sys.argv[1:])
target.mkdir(parents=True, exist_ok=True)
for name in ("baseline-prof", "startup-prof"):
    rules = {}
    # Every run is there twice, once with its time in the name.
    for file in source.rglob(f"*-{name}.txt"):
        for line in file.read_text().split():
            # Bridges to a lambda, named after a random hash. They look like keys, and R8 puts most of them into their callers.
            if "$r8$lambda$" in line:
                continue
            letters, rule = re.fullmatch(r"([HSP]*)(L.+)", line).groups()
            rules.setdefault(rule, set()).update(letters)
    lines = ["".join(letter for letter in "HSP" if letter in rules[rule]) + rule for rule in sorted(rules)]
    own = sum("io/github/handsomevictor/weather" in rule for rule in rules)
    if own < 100:
        sys.exit(f"FAILED: {name} has only {own} lines of the app itself. The files in git are as they were.")
    (target / f"{name}.txt").write_text("\n".join(lines) + "\n")
    print(f"{target}/{name}.txt: {len(lines)} lines, {own} of them from the app itself")
END

# A few other names look like a key too, and the scan before every commit refuses them. The app works without these lines.
export GIT_INDEX_FILE="$work/index"
git read-tree HEAD
git add "$profiles"
python3 -I scripts/scan_files.py staged 2>"$work/refused" || true
unset GIT_INDEX_FILE
python3 - "$work/refused" <<'END'
import collections
import pathlib
import re
import sys

refused = collections.defaultdict(set)
for line in open(sys.argv[1]):
    found = re.fullmatch(r"Secret .* in line ([0-9]+): '(.*)'\n", line)
    if not found:
        sys.exit("The scan for secrets says: " + line)
    number, path = found.groups()
    refused[pathlib.Path(path)].add(int(number))
for path, numbers in refused.items():
    lines = path.read_text().splitlines(keepends=True)
    path.write_text("".join(line for number, line in enumerate(lines, 1) if number not in numbers))
    print(f"{path}: {len(numbers)} lines left out, because their names look like a key")
END
