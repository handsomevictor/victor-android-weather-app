#!/usr/bin/env bash
# Usage: scripts/scan-secrets.sh staged|history
# Fails when gitleaks finds something, when scan_files.py refuses a file, or when
# a scanner is missing. It never prints the secret, only the file, line and rule.
# "gitleaks:allow" comments and .gitleaksignore files cannot switch it off.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
gitleaks="$PWD/.toolchain/bin/gitleaks"
[ -x "$gitleaks" ] || { echo "gitleaks is missing. Run scripts/setup-toolchain.sh base" >&2; exit 1; }
# The result must not depend on the git settings of the person who runs it.
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null

scan() {
  "$gitleaks" git "$@" --redact --verbose --no-banner --no-color --log-level warn \
    --ignore-gitleaks-allow --config .gitleaks.toml .
}
rc=0
case "${1:-}" in
  staged)  scan --pre-commit --staged || rc=1 ;;
  history) scan --log-opts="--all -m" || rc=1 ;;  # -m: also what only a merge added
  *) echo "Usage: $0 staged|history" >&2; exit 2 ;;
esac
python3 -I scripts/scan_files.py "$1" || rc=1
if [ "$1" = history ]; then
  # A copy without the older commits passes too, but it proves much less.
  note=""; [ "$(git rev-parse --is-shallow-repository)" = false ] || note=", but older ones are missing here"
  echo "Commits scanned: $(git rev-list --all --count)$note"
fi
[ "$rc" = 0 ] || echo "Blocked: remove the findings above from the commit." >&2
exit "$rc"
