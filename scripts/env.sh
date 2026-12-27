# Source this file before any project command:  source scripts/env.sh
# It only exports variables for the current shell. It changes no global config.
# Works in bash and zsh.

_vaw_self="${BASH_SOURCE[0]:-${(%):-%x}}"
VAW_ROOT="$(cd "$(dirname "$_vaw_self")/.." && pwd -P)"
unset _vaw_self
export VAW_ROOT
export VAW_TOOLCHAIN="$VAW_ROOT/.toolchain"
# Other working copies (git worktrees) link to the toolchain of the first one. All of them use its
# real path, because the build tools remember the path of the SDK.
[ ! -d "$VAW_TOOLCHAIN" ] || VAW_TOOLCHAIN="$(cd "$VAW_TOOLCHAIN" && pwd -P)"
# Fake home for tools that insist on writing to $HOME (see scripts/bin/).
export VAW_TOOL_HOME="$VAW_TOOLCHAIN/home"

export JAVA_HOME="$VAW_TOOLCHAIN/jdk/Contents/Home"
export ANDROID_HOME="$VAW_TOOLCHAIN/android-sdk"
export ANDROID_USER_HOME="$VAW_TOOLCHAIN/android-user"     # debug.keystore lives here
export ANDROID_EMULATOR_HOME="$VAW_TOOLCHAIN/android-user"
export ANDROID_AVD_HOME="$VAW_TOOLCHAIN/avd"
export GRADLE_USER_HOME="$VAW_TOOLCHAIN/gradle"

# The shell of a developer may hold keys for other things. No command of this project needs them, and a listing of the
# environment would show them. CI is left alone, because the workflows hand their secrets over by the environment.
if [ -z "${CI:-}" ]; then
  while IFS= read -r _vaw_name; do
    case "$_vaw_name" in
      ''|VAW_*) ;;
      *) unset "$_vaw_name" ;;
    esac
  done <<EOF_NAMES
$(env | LC_ALL=C sed -nE 's/^([A-Za-z0-9_]*(SECRET|TOKEN|PASSWORD|PASSWD|ACCESS_KEY|API_KEY|PRIVATE_KEY|CREDENTIAL)[A-Za-z0-9_]*)=.*/\1/p')
EOF_NAMES
  unset _vaw_name
fi

# Other programs on this machine may run their own adb server (5037) and
# emulators (5554-5585). Use a private server on its own port, never scan their
# ports, and start our emulators above the range their server scans.
export ANDROID_ADB_SERVER_PORT=5137
export ADB_LOCAL_TRANSPORT_MAX_PORT=5553
export ADB_MDNS_AUTO_CONNECT=0
export VAW_EMULATOR_PORT_BASE=5640

# Gradle and the Kotlin daemon write to the Java "user.home".
export JAVA_TOOL_OPTIONS="-Duser.home=$VAW_TOOL_HOME"

# The build daemons of this project have their own register. The priority is normal: with a low one, a build gets no time at all
# while other programs are busy. scripts/start-emulator.sh waits when four emulators of this project are running.
export VAW_MAX_EMULATORS="${VAW_MAX_EMULATORS:-4}"
_vaw_daemons=dev
export GRADLE_OPTS="\"-Dorg.gradle.daemon.registry.base=$VAW_TOOLCHAIN/gradle-daemons/$_vaw_daemons\" -Dorg.gradle.daemon.idletimeout=600000 -Dorg.gradle.workers.max=5"
unset _vaw_daemons

# Always first in PATH, also when this file is sourced again.
_vaw_path="$VAW_ROOT/scripts/bin:$VAW_TOOLCHAIN/bin:$JAVA_HOME/bin"
PATH="$_vaw_path:${PATH//"$_vaw_path:"/}"
export PATH
unset _vaw_path
