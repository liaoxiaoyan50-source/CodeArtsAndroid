#!/system/bin/sh
# Run the official CodeArts CLI local web server inside the app-managed PRoot Linux guest.
set -eu
: "${PROOT_BIN:?PROOT_BIN is required}"
SYSTEM_LINKER64="${SYSTEM_LINKER64:-/system/bin/linker64}"
: "${PROOT_LOADER:?PROOT_LOADER is required}"
: "${ROOTFS_DIR:?ROOTFS_DIR is required}"
: "${WORKSPACE_DIR:?WORKSPACE_DIR is required}"

CLI_PATH_IN_ROOT="/root/.codeartsdoer/installers/codearts"
CLI_PATH_ON_HOST="$ROOTFS_DIR$CLI_PATH_IN_ROOT"

[ -x "$PROOT_BIN" ] || { echo "PRoot missing or not executable: $PROOT_BIN" >&2; exit 20; }
[ -x "$SYSTEM_LINKER64" ] || { echo "Android system linker64 missing or not executable: $SYSTEM_LINKER64" >&2; exit 27; }
[ -x "$PROOT_LOADER" ] || { echo "PRoot loader missing or not executable: $PROOT_LOADER" >&2; exit 26; }
export PROOT_LOADER
[ -f "$ROOTFS_DIR/etc/os-release" ] || { echo "Debian/Ubuntu rootfs incomplete: $ROOTFS_DIR" >&2; exit 21; }
[ -x "$CLI_PATH_ON_HOST" ] || { echo "Official CodeArts CLI missing: $CLI_PATH_IN_ROOT" >&2; exit 22; }
[ -d "$WORKSPACE_DIR" ] || { echo "Workspace directory missing: $WORKSPACE_DIR" >&2; exit 23; }
[ -n "${CODEARTS_SERVER_USERNAME:-}" ] || { echo "Local server username missing" >&2; exit 24; }
[ -n "${CODEARTS_SERVER_PASSWORD:-}" ] || { echo "Local server password missing" >&2; exit 25; }

export HOME=/root
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/.codeartsdoer/installers"
export LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color TMPDIR=/tmp PROOT_NO_SECCOMP=1

exec "$SYSTEM_LINKER64" "$PROOT_BIN" \
  --link2symlink --kill-on-exit -0 -r "$ROOTFS_DIR" \
  -b /dev -b /proc -b /sys -b "$WORKSPACE_DIR:/workspace" \
  -w /workspace "$CLI_PATH_IN_ROOT" serve --hostname 127.0.0.1 --port 4096
