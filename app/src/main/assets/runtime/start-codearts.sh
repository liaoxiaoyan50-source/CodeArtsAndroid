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
echo "[CodeArts preflight] starting the official local Web management service at http://127.0.0.1:4097/"
echo "[CodeArts preflight] mDNS is disabled; the service remains loopback-only."

# Export the exact OpenAPI contract only AFTER the Web server is ready. Running
# `codearts generate` alongside `serve` on cold start competes for PRoot/CPU
# and can noticeably delay the first page. Keep this background-only and cached.
(
  set +e
  API_DOC="$KERNEL_DATA_DIR/codearts-openapi.raw"
  API_DOC_VERSION_FILE="$KERNEL_DATA_DIR/codearts-openapi.version"
  API_DOC_CURRENT_VERSION_FILE="$KERNEL_DATA_DIR/codearts-openapi.current-version"
  API_DOC_TMP="$API_DOC.tmp"
  API_DOC_VERSION_TMP="$API_DOC_VERSION_FILE.tmp"
  API_DOC_CURRENT_VERSION_TMP="$API_DOC_CURRENT_VERSION_FILE.tmp"
  API_DOC_ERROR="$KERNEL_DATA_DIR/codearts-generate.stderr"
  mkdir -p "$KERNEL_DATA_DIR"

  echo "[CodeArts API contract] Waiting for the Web server before background export…"
  ready=0
  for attempt in $(seq 1 45); do
    if curl --silent --show-error --max-time 1 --output /dev/null \
      --user "$CODEARTS_SERVER_USERNAME:$CODEARTS_SERVER_PASSWORD" \
      --write-out '%{http_code}' http://127.0.0.1:4097/ 2>/dev/null | grep -Eq '^(200|30[0-9])$'; then
      ready=1
      break
    fi
    sleep 1
  done
  if [ "$ready" -ne 1 ]; then
    echo "[CodeArts API contract] Service readiness timed out; defer export until next startup."
    exit 0
  fi

  CLI_VERSION="$("$CLI_BIN" --version 2>/dev/null | tail -n 1 | tr -d '\\r' || true)"
  if [ -n "$CLI_VERSION" ]; then
    printf '%s\\n' "$CLI_VERSION" > "$API_DOC_CURRENT_VERSION_TMP"
    mv "$API_DOC_CURRENT_VERSION_TMP" "$API_DOC_CURRENT_VERSION_FILE"
  else
    rm -f "$API_DOC_CURRENT_VERSION_TMP" "$API_DOC_CURRENT_VERSION_FILE"
  fi
  SAVED_API_VERSION=""
  if [ -r "$API_DOC_VERSION_FILE" ]; then
    SAVED_API_VERSION="$(cat "$API_DOC_VERSION_FILE" 2>/dev/null || true)"
  fi

  if [ -s "$API_DOC" ] && [ -n "$CLI_VERSION" ] && [ "$CLI_VERSION" = "$SAVED_API_VERSION" ]; then
    echo "[CodeArts API contract] Reusing cached OpenAPI for CLI $CLI_VERSION"
  else
    rm -f "$API_DOC_TMP" "$API_DOC_VERSION_TMP"
    echo "[CodeArts API contract] Exporting installed CLI OpenAPI in the background…"
    if timeout 30s "$CLI_BIN" generate > "$API_DOC_TMP" 2> "$API_DOC_ERROR" &&
      [ -s "$API_DOC_TMP" ] && grep -q '"paths"' "$API_DOC_TMP"; then
      mv "$API_DOC_TMP" "$API_DOC"
      printf '%s\\n' "$CLI_VERSION" > "$API_DOC_VERSION_TMP"
      mv "$API_DOC_VERSION_TMP" "$API_DOC_VERSION_FILE"
      echo "[CodeArts API contract] Exported $(wc -c < "$API_DOC") bytes for CLI $CLI_VERSION"
    else
      rm -f "$API_DOC_TMP" "$API_DOC_VERSION_TMP"
      echo "[CodeArts API contract] Export failed or returned no OpenAPI paths; existing cache was preserved."
    fi
  fi
) &

# Keep the service in the foreground from the Android Service's perspective while
# allowing the contract exporter to run after the HTTP endpoint becomes ready.
"$CLI_BIN" serve --hostname 127.0.0.1 --port 4097 &
SERVE_PID=$!
trap 'kill "$SERVE_PID" 2>/dev/null || true' EXIT
wait "$SERVE_PID"
GUEST_ENTRYPOINT
chmod 700 "$GUEST_ENTRYPOINT_HOST"

export HOME=/root USERPROFILE=/root USER=root LOGNAME=root
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/.codeartsdoer/installers"
export LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color TMPDIR=/tmp PROOT_NO_SECCOMP=1

exec "$SYSTEM_LINKER64" "$PROOT_BIN" \
  --link2symlink --kill-on-exit -0 -r "$ROOTFS_DIR" \
  -b /dev -b /proc -b /sys -b "$WORKSPACE_DIR:/workspace" \
  -w /workspace /bin/bash /tmp/codearts-serve-entrypoint.sh
