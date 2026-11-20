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
GUEST_ENTRYPOINT_HOST="$ROOTFS_DIR/tmp/codearts-serve-entrypoint.sh"

[ -x "$PROOT_BIN" ] || { echo "PRoot missing or not executable: $PROOT_BIN" >&2; exit 20; }
[ -x "$SYSTEM_LINKER64" ] || { echo "Android system linker64 missing or not executable: $SYSTEM_LINKER64" >&2; exit 27; }
[ -x "$PROOT_LOADER" ] || { echo "PRoot loader missing or not executable: $PROOT_LOADER" >&2; exit 26; }
export PROOT_LOADER
[ -f "$ROOTFS_DIR/etc/os-release" ] || { echo "Debian/Ubuntu rootfs incomplete: $ROOTFS_DIR" >&2; exit 21; }
[ -x "$CLI_PATH_ON_HOST" ] || { echo "Official CodeArts CLI missing: $CLI_PATH_IN_ROOT" >&2; exit 22; }
[ -d "$WORKSPACE_DIR" ] || { echo "Workspace directory missing: $WORKSPACE_DIR" >&2; exit 23; }
[ -n "${CODEARTS_SERVER_USERNAME:-}" ] || { echo "Local server username missing" >&2; exit 24; }
[ -n "${CODEARTS_SERVER_PASSWORD:-}" ] || { echo "Local server password missing" >&2; exit 25; }

mkdir -p "$ROOTFS_DIR/tmp"
cat > "$GUEST_ENTRYPOINT_HOST" <<'GUEST_ENTRYPOINT'
#!/usr/bin/env bash
set -eu

# Keep the same Unix home/profile for the CLI launcher and its child kernel process.
export HOME=/root
export USERPROFILE=/root
export USER=root
export LOGNAME=root
export XDG_CONFIG_HOME=/root/.config
export KERNEL_CONFIG_DIR=/root/.codeartsdoer
export KERNEL_DATA_DIR=/root/.codeartsdoer/cli-data
export OPENCODE_CONFIG=/root/.codeartsdoer/codearts_cli.json
export OPENCODE_CONFIG_FILE=codearts_cli.json,codearts_cli.jsonc
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/.codeartsdoer/installers"
export LANG=C.UTF-8
export LC_ALL=C.UTF-8
export TERM=xterm-256color
export TMPDIR=/tmp

SETTINGS_FILE="$HOME/.codeartsdoer/cli-data/settings.json"
echo "[CodeArts preflight] uid=$(id -u) user=$(id -un)"
echo "[CodeArts preflight] HOME=$HOME USERPROFILE=$USERPROFILE XDG_CONFIG_HOME=$XDG_CONFIG_HOME"
echo "[CodeArts preflight] KERNEL_CONFIG_DIR=$KERNEL_CONFIG_DIR KERNEL_DATA_DIR=$KERNEL_DATA_DIR"
echo "[CodeArts preflight] PWD=$PWD physical_pwd=$(pwd -P)"
echo "[CodeArts preflight] workspace_realpath=$(readlink -f /workspace)"
if [ -r "$SETTINGS_FILE" ]; then
  echo "[CodeArts preflight] settings_file=$SETTINGS_FILE"
  grep -E '"enabled"[[:space:]]*:' "$SETTINGS_FILE" | head -n 1 || true
  if sed -n '/"folderTrust"/,/}/p' "$SETTINGS_FILE" | grep -Eq '"enabled"[[:space:]]*:[[:space:]]*true'; then
    echo "[CodeArts preflight] security.folderTrust.enabled=true"
  elif sed -n '/"folderTrust"/,/}/p' "$SETTINGS_FILE" | grep -Eq '"enabled"[[:space:]]*:[[:space:]]*false'; then
    echo "[CodeArts preflight] security.folderTrust.enabled=false"
  else
    echo "[CodeArts preflight] security.folderTrust.enabled=default(true)"
  fi
  if grep -Fq '"/workspace"' "$SETTINGS_FILE"; then
    echo "[CodeArts preflight] security.trustedFolders contains /workspace=true"
  else
    echo "[CodeArts preflight] security.trustedFolders contains /workspace=false"
  fi
else
  echo "[CodeArts preflight] settings_file_missing_or_unreadable=$SETTINGS_FILE"
fi
stat -c '[CodeArts preflight] workspace_mode=%a owner=%u:%g path=%n' /workspace 2>&1 || true
CLI_BIN="$HOME/.codeartsdoer/installers/codearts"
echo "[CodeArts preflight] starting the official local Web management service at http://127.0.0.1:4096/"
echo "[CodeArts preflight] mDNS is disabled; the service remains loopback-only."

exec "$CLI_BIN" serve --hostname 127.0.0.1 --port 4096
GUEST_ENTRYPOINT
chmod 700 "$GUEST_ENTRYPOINT_HOST"

export HOME=/root USERPROFILE=/root USER=root LOGNAME=root
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/.codeartsdoer/installers"
export LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color TMPDIR=/tmp PROOT_NO_SECCOMP=1

exec "$SYSTEM_LINKER64" "$PROOT_BIN" \
  --link2symlink --kill-on-exit -0 -r "$ROOTFS_DIR" \
  -b /dev -b /proc -b /sys -b "$WORKSPACE_DIR:/workspace" \
  -w /workspace /bin/bash /tmp/codearts-serve-entrypoint.sh
