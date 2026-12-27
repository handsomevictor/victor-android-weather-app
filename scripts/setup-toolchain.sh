#!/usr/bin/env bash
# Download the whole toolchain into .toolchain/ (macOS arm64). Safe to re-run.
# Nothing is installed globally. Every archive is pinned and checksum-verified;
# SDK packages are verified by sdkmanager itself.
# Usage: scripts/setup-toolchain.sh [base|sdk|images|avds|python|all]
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/env.sh

[ "$(uname -s)-$(uname -m)" = "Darwin-arm64" ] || { echo "This script supports macOS arm64 only." >&2; exit 1; }

dl="$VAW_TOOLCHAIN/downloads"
mkdir -p "$dl" "$VAW_TOOLCHAIN"/{bin,lib,home,avd,android-user,gradle,android-sdk/cmdline-tools}

fetch() { # url algo checksum -> prints path
  local out="$dl/${1##*/}"; out="${out//%2B/+}"
  if [ ! -f "$out" ] || ! echo "$3  $out" | shasum -a "$2" -c - >/dev/null 2>&1; then
    curl -fL --retry 3 -sS -o "$out" "$1"
    echo "$3  $out" | shasum -a "$2" -c - >/dev/null || { echo "Checksum mismatch: $1" >&2; rm -f "$out"; return 1; }
  fi
  echo "$out"
}

base() {
  if [ ! -x "$JAVA_HOME/bin/java" ]; then
    f=$(fetch "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_aarch64_mac_hotspot_21.0.13.1_2.tar.gz" \
      256 48067f2b7c958ed104a9d8a5749be7d25220b0a356b4d2d1bcfaab3e16ad0b14)
    rm -rf "$VAW_TOOLCHAIN/jdk"; mkdir -p "$VAW_TOOLCHAIN/jdk"
    tar -xzf "$f" -C "$VAW_TOOLCHAIN/jdk" --strip-components 1
  fi
  if [ ! -x "$VAW_TOOLCHAIN/bin/gitleaks" ]; then
    f=$(fetch "https://github.com/gitleaks/gitleaks/releases/download/v8.30.1/gitleaks_8.30.1_darwin_arm64.tar.gz" \
      256 b40ab0ae55c505963e365f271a8d3846efbc170aa17f2607f13df610a9aeb6a5)
    tar -xzf "$f" -C "$VAW_TOOLCHAIN/bin" gitleaks
  fi
  if [ ! -x "$VAW_TOOLCHAIN/bin/actionlint" ]; then
    f=$(fetch "https://github.com/rhysd/actionlint/releases/download/v1.7.12/actionlint_1.7.12_darwin_arm64.tar.gz" \
      256 aba9ced2dee8d27fecca3dc7feb1a7f9a52caefa1eb46f3271ea66b6e0e6953f)
    tar -xzf "$f" -C "$VAW_TOOLCHAIN/bin" actionlint
  fi
  if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
    f=$(fetch "https://dl.google.com/android/repository/commandlinetools-mac_arm64-17093898_latest.zip" \
      1 5b48dd166df0f8c1fd468a2420f1b763df069a9c)
    rm -rf "$ANDROID_HOME/cmdline-tools/latest" "$dl/clt"; mkdir -p "$dl/clt"
    unzip -q "$f" -d "$dl/clt"
    mv "$dl/clt/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"; rmdir "$dl/clt"
  fi
  # Repository-level git settings only.
  git config core.hooksPath .githooks
}

licenses() {
  mkdir -p "$ANDROID_HOME/licenses"
  yes 2>/dev/null | sdkmanager --licenses >/dev/null || true
}

# Install independent packages in parallel; fail if any of them fails.
install_all() {
  local pids=() pkg rc=0
  for pkg in "$@"; do
    sdkmanager --install "$pkg" >"$dl/$(echo "$pkg" | tr ';' '_').log" 2>&1 &
    pids+=("$!")
  done
  for pid in "${pids[@]}"; do wait "$pid" || rc=1; done
  [ "$rc" = 0 ] || { echo "An SDK package failed, see $dl/*.log" >&2; return 1; }
}

sdk() {
  licenses
  install_all "platform-tools" "emulator" "platforms;android-37.2" "build-tools;37.0.0"
}

images() {
  licenses
  install_all \
    "system-images;android-37.2;default;arm64-v8a" \
    "system-images;android-37.2;google_apis;arm64-v8a" \
    "system-images;android-33;google_apis;arm64-v8a" \
    "system-images;android-34;google_apis;arm64-v8a"
}

# The four emulators of docs/09-testing.md. Existing ones are left alone.
avds() {
  local name image device
  while read -r name image device; do
    [ -d "$ANDROID_AVD_HOME/$name.avd" ] && continue
    echo no | avdmanager --silent create avd --name "$name" --package "$image" --device "$device" >/dev/null
  done <<'LIST'
vaw_aosp system-images;android-37.2;default;arm64-v8a pixel_9
vaw_google system-images;android-37.2;google_apis;arm64-v8a pixel_9
vaw_api33 system-images;android-33;google_apis;arm64-v8a pixel_7
vaw_api34 system-images;android-34;google_apis;arm64-v8a pixel_7
LIST
}

# For the scripts in tools/ and their tests. The only step that needs something on this computer: Python 3.13.
python_tools() {
  [ -x "$VAW_TOOLCHAIN/venv/bin/python" ] || python3.13 -m venv "$VAW_TOOLCHAIN/venv"
  "$VAW_TOOLCHAIN/venv/bin/python" -m pip install --quiet --no-cache-dir --disable-pip-version-check \
    --requirement tools/globe/requirements.txt
}

case "${1:-all}" in
  base) base ;;
  sdk) sdk ;;
  images) images ;;
  avds) avds ;;
  python) python_tools ;;
  all) base; sdk; images; avds; python_tools ;;
  *) echo "Usage: $0 [base|sdk|images|avds|python|all]" >&2; exit 2 ;;
esac
echo "Toolchain step '${1:-all}' done."
