#!/usr/bin/env bash
# Run a command that may write inside this repository and its toolchain but nowhere else in the
# user's home directory. It also cannot reach the default adb server (port 5037).
# It cannot open a USB device either: only one adb server can have a phone, and ours would take it away from other programs.
# adb has no switch for that (ADB_USB=0 has no effect in 37.0.3). Only scripts/install-on-phone.sh sets VAW_USB=yes.
# Isolation is enforced by macOS, not by good manners.
# Usage: scripts/sandbox.sh <command> [args...]
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
# In a git worktree this is a link to the toolchain of the first working copy.
toolchain="$(cd "$root/.toolchain" 2>/dev/null && pwd -P || echo "$root/.toolchain")"
real_home="$(dscl . -read "/Users/$(id -un)" NFSHomeDirectory | awk '{print $2}')"
# A Gradle daemon that was started outside the sandbox would build outside of it.
export GRADLE_OPTS="${GRADLE_OPTS:-} -Dorg.gradle.daemon=false"
if [ "$(uname -s)" != Darwin ]; then exec "$@"; fi
# Sandboxes cannot be nested. Do not trust a variable for this: when a sandbox
# cannot be applied, continue only if the active one really protects the home,
# the folder around this repository and the global tool configuration.
if ! /usr/bin/sandbox-exec -p '(version 1)(allow default)' /usr/bin/true 2>/dev/null; then
  outer="$root"
  for folder in "$real_home" "$(dirname "$outer")" "$real_home"/{Documents,Library,.android,.gradle,.config}; do
    if [ -w "$folder" ]; then
      echo "sandbox.sh: no sandbox available and $folder is writable. Refusing to run." >&2
      exit 1
    fi
  done
  exec "$@"
fi
usb='(deny iokit-open (iokit-user-client-class-regex #"USB"))'
[ "${VAW_USB:-}" != yes ] || usb=
exec /usr/bin/sandbox-exec \
  -D "HOME_DIR=$real_home" -D "ROOT=$root" -D "TOOLCHAIN=$toolchain" \
  -p '(version 1)
      (allow default)
      (deny file-write* (subpath (param "HOME_DIR")))
      (allow file-write* (subpath (param "ROOT")) (subpath (param "TOOLCHAIN")))
      (deny network-outbound (remote ip "localhost:5037"))'"$usb" \
  "$@"
