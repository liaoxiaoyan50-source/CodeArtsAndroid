#!/system/bin/sh
# Launch the official interactive CodeArts attach TUI in an Ubuntu PTY.
set -eu

: "${PROOT_BIN:?PROOT_BIN is required}"
SYSTEM_LINKER64="${SYSTEM_LINKER64:-/system/bin/linker64}"
: "${PROOT_LOADER:?PROOT_LOADER is required}"
: "${ROOTFS_DIR:?ROOTFS_DIR is required}"
: "${WORKSPACE_DIR:?WORKSPACE_DIR is required}"
: "${CODEARTS_SERVER_USERNAME:?CODEARTS_SERVER_USERNAME is required}"
: "${CODEARTS_SERVER_PASSWORD:?CODEARTS_SERVER_PASSWORD is required}"
: "${CODEARTS_ATTACH_COMMAND:?CODEARTS_ATTACH_COMMAND is required}"

CLI_PATH_IN_ROOT="/root/.codeartsdoer/installers/codearts"
CLI_PATH_ON_HOST="$ROOTFS_DIR$CLI_PATH_IN_ROOT"
GUEST_ENTRYPOINT_HOST="$ROOTFS_DIR/tmp/codearts-attach-entrypoint.sh"

[ -x "$PROOT_BIN" ] || { echo "PRoot missing or not executable: $PROOT_BIN" >&2; exit 20; }
[ -x "$SYSTEM_LINKER64" ] || { echo "Android system linker64 missing or not executable: $SYSTEM_LINKER64" >&2; exit 27; }
[ -x "$PROOT_LOADER" ] || { echo "PRoot loader missing or not executable: $PROOT_LOADER" >&2; exit 26; }
[ -f "$ROOTFS_DIR/etc/os-release" ] || { echo "Ubuntu rootfs incomplete: $ROOTFS_DIR" >&2; exit 21; }
[ -x "$CLI_PATH_ON_HOST" ] || { echo "Official CodeArts CLI missing: $CLI_PATH_IN_ROOT" >&2; exit 22; }
[ -d "$WORKSPACE_DIR" ] || { echo "Workspace directory missing: $WORKSPACE_DIR" >&2; exit 23; }

mkdir -p "$ROOTFS_DIR/tmp"
cat > "$GUEST_ENTRYPOINT_HOST" <<'GUEST_ENTRYPOINT'
#!/usr/bin/env bash
set -euo pipefail

export HOME=/root USERPROFILE=/root USER=root LOGNAME=root
export XDG_CONFIG_HOME=/root/.config
export KERNEL_CONFIG_DIR=/root/.codeartsdoer
export KERNEL_DATA_DIR=/root/.codeartsdoer/cli-data
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/.codeartsdoer/installers"
export LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color TMPDIR=/tmp

CLI_BIN="$HOME/.codeartsdoer/installers/codearts"
if ! command -v script >/dev/null 2>&1; then
  echo "[CodeArtsAndroid] util-linux script(1) is missing; installing the PTY helper for this existing Ubuntu runtime…"
  export DEBIAN_FRONTEND=noninteractive
  apt-get update
  apt-get install -y --no-install-recommends util-linux
fi
if ! command -v script >/dev/null 2>&1; then
  echo "util-linux installation completed without script(1); cannot start the official TUI."
  exit 31
fi
if [ -z "${CODEARTS_SERVER_USERNAME:-}" ] || [ -z "${CODEARTS_SERVER_PASSWORD:-}" ]; then
  echo "Local CodeArts attach credentials are missing."
  exit 32
fi
if [ -z "${CODEARTS_ATTACH_COMMAND:-}" ]; then
  echo "Local CodeArts attach command is missing."
  exit 33
fi

echo "[CodeArtsAndroid] Connecting official CodeArts TUI to the phone-local CLI service…"
exec script -q -e -c "$CODEARTS_ATTACH_COMMAND" /dev/null
GUEST_ENTRYPOINT
chmod 700 "$GUEST_ENTRYPOINT_HOST"

export HOME=/root USERPROFILE=/root USER=root LOGNAME=root
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
export LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color TMPDIR=/tmp PROOT_NO_SECCOMP=1
export PROOT_LOADER

exec "$SYSTEM_LINKER64" "$PROOT_BIN" \
  --link2symlink --kill-on-exit -0 -r "$ROOTFS_DIR" \
  -b /dev -b /proc -b /sys -b "$WORKSPACE_DIR:/workspace" \
  -w /workspace /bin/bash /tmp/codearts-attach-entrypoint.sh
