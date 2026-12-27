#!/usr/bin/env bash
# Tests before every commit. JVM only, no emulator, no network.
# Runs the core tests and the tests of what has changed.
# Usage: scripts/test-quick.sh [package or class name ...]
#   scripts/test-quick.sh                  core tests only
#   scripts/test-quick.sh data.remote      core tests and everything in that package
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh
export VAW_PROPERTY_ITERATIONS="${VAW_PROPERTY_ITERATIONS:-50}"
tasks=(:app:coreTest)
if [ $# -gt 0 ]; then
  tasks+=(:app:testDebugUnitTest)
  for scope in "$@"; do tasks+=(--tests "*$scope*"); done
fi
./gradlew --quiet --console=plain "${tasks[@]}"
echo "Quick tests passed."
