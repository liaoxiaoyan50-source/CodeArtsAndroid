#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LAUNCHER="$ROOT/app/src/main/assets/runtime/start-codearts.sh"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }

mkdir -p "$TMP/rootfs/root/.codeartsdoer/installers" "$TMP/rootfs/etc" "$TMP/workspace" "$TMP/bin" "$TMP/native-lib"
touch "$TMP/native-lib/libproot-loader.so"
chmod +x "$TMP/native-lib/libproot-loader.so"
printf 'ID=debian\nVERSION_ID=12\n' > "$TMP/rootfs/etc/os-release"
touch "$TMP/rootfs/root/.codeartsdoer/installers/codearts"
chmod +x "$TMP/rootfs/root/.codeartsdoer/installers/codearts"
cat > "$TMP/bin/proot" <<'STUB'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$PROOT_ARGS_FILE"
printf '%s\n' "$CODEARTS_SERVER_USERNAME" > "$PROOT_USERNAME_FILE"
printf '%s\n' "$CODEARTS_SERVER_PASSWORD" > "$PROOT_PASSWORD_FILE"
printf '%s\n' "$HOME|$USERPROFILE|$USER|$LOGNAME" > "$PROOT_HOST_ENV_FILE"
STUB
chmod +x "$TMP/bin/proot"
cat > "$TMP/bin/linker64" <<'STUB'
#!/usr/bin/env bash
target="$1"
shift
exec "$target" "$@"
STUB
chmod +x "$TMP/bin/linker64"
export SYSTEM_LINKER64="$TMP/bin/linker64"
export PROOT_ARGS_FILE="$TMP/args"
export PROOT_USERNAME_FILE="$TMP/username"
export PROOT_PASSWORD_FILE="$TMP/password"
export PROOT_HOST_ENV_FILE="$TMP/host-env"
export PROOT_BIN="$TMP/bin/proot"
export PROOT_LOADER="$TMP/native-lib/libproot-loader.so"
export ROOTFS_DIR="$TMP/rootfs"
export WORKSPACE_DIR="$TMP/workspace"
export CODEARTS_SERVER_USERNAME=mobile-test-user CODEARTS_SERVER_PASSWORD=mobile-test-password

/bin/sh "$LAUNCHER"
contains() { grep -Fxq -- "$1" "$PROOT_ARGS_FILE"; }
contains /bin/bash || fail "guest diagnostics entrypoint must run inside Ubuntu bash"
contains /tmp/codearts-serve-entrypoint.sh || fail "guest entrypoint path missing"
contains --kill-on-exit || fail "PRoot descendants must be cleaned up"
contains "$TMP/workspace:/workspace" || fail "workspace bind mount missing"
! grep -Fq -- "0.0.0.0" "$PROOT_ARGS_FILE" || fail "wildcard bind forbidden"

GUEST_SCRIPT="$TMP/rootfs/tmp/codearts-serve-entrypoint.sh"
[[ -s "$GUEST_SCRIPT" ]] || fail "guest entrypoint not written into Ubuntu rootfs"
bash -n "$GUEST_SCRIPT" || fail "generated Ubuntu entrypoint must be valid Bash"
grep -Fq 'export HOME=/root' "$GUEST_SCRIPT" || fail "guest HOME must be explicit"
grep -Fq 'export USERPROFILE=/root' "$GUEST_SCRIPT" || fail "guest USERPROFILE must be explicit"
grep -Fq 'export KERNEL_DATA_DIR=/root/.codeartsdoer/cli-data' "$GUEST_SCRIPT" || fail "CodeArts KERNEL_DATA_DIR must explicitly match APK settings path"
grep -Fq 'export KERNEL_CONFIG_DIR=/root/.codeartsdoer' "$GUEST_SCRIPT" || fail "CodeArts KERNEL_CONFIG_DIR must be explicit"
grep -Fq 'settings_file=$SETTINGS_FILE' "$GUEST_SCRIPT" || fail "guest settings path must be logged"
grep -Fq 'security.folderTrust.enabled' "$GUEST_SCRIPT" || fail "nested folder trust state must be logged"
grep -Fq 'security.trustedFolders contains /workspace' "$GUEST_SCRIPT" || fail "workspace trust membership must be logged"
grep -Fq 'SETTINGS_FILE="$HOME/.codeartsdoer/cli-data/settings.json"' "$GUEST_SCRIPT" || fail "guest settings path missing"
grep -Fq 'grep -E' "$GUEST_SCRIPT" || fail "guest must log the enabled setting read by its process"
grep -Fq 'CLI_BIN="$HOME/.codeartsdoer/installers/codearts"' "$GUEST_SCRIPT" || fail "official CodeArts CLI path missing"
grep -Fq '"$CLI_BIN" serve --hostname 127.0.0.1 --port 4097 &' "$GUEST_SCRIPT" || fail "CodeArts serve must start without waiting for OpenAPI export"
grep -Fq 'wait "$SERVE_PID"' "$GUEST_SCRIPT" || fail "Android runtime service must wait on the serve process"
grep -Fq 'Waiting for the Web server before background export' "$GUEST_SCRIPT" || fail "OpenAPI export must wait until Web UI readiness"
grep -Fq 'curl --silent --show-error --max-time 1' "$GUEST_SCRIPT" || fail "deferred API export readiness probe missing"
grep -Fq 'mDNS is disabled' "$GUEST_SCRIPT" || fail "local Web UI must remain loopback-only without mDNS"
grep -Fq 'API_DOC="$KERNEL_DATA_DIR/codearts-openapi.raw"' "$GUEST_SCRIPT" || fail "OpenAPI output must be stored in the CLI data directory"
grep -Fq 'API_DOC_VERSION_FILE="$KERNEL_DATA_DIR/codearts-openapi.version"' "$GUEST_SCRIPT" || fail "OpenAPI cache must be keyed by CLI version"
grep -Fq 'API_DOC_CURRENT_VERSION_FILE="$KERNEL_DATA_DIR/codearts-openapi.current-version"' "$GUEST_SCRIPT" || fail "current CLI version must be recorded for contract readiness"
grep -Fq 'timeout 30s "$CLI_BIN" generate' "$GUEST_SCRIPT" || fail "OpenAPI export must be bounded"
grep -Fq "grep -q '\"paths\"'" "$GUEST_SCRIPT" || fail "only an OpenAPI document with paths may replace the cached contract"
grep -Fq ') &' "$GUEST_SCRIPT" || fail "OpenAPI export must run asynchronously and not delay serve startup"
[[ "$(cat "$TMP/username")" == "$CODEARTS_SERVER_USERNAME" ]] || fail "username not inherited"
[[ "$(cat "$TMP/password")" == "$CODEARTS_SERVER_PASSWORD" ]] || fail "password not inherited"
[[ "$(cat "$TMP/host-env")" == "/root|/root|root|root" ]] || fail "host identity variables not exported"
echo "PASS: server startup sets explicit HOME/USERPROFILE and logs guest workspace trust context"

if PROOT_BIN="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing PRoot should fail"; fi
if SYSTEM_LINKER64="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing system linker should fail"; fi
if PROOT_LOADER="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing PRoot loader should fail"; fi
if env -u CODEARTS_SERVER_PASSWORD /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing password should fail"; fi
mv "$TMP/rootfs/root/.codeartsdoer/installers/codearts" "$TMP/codearts.saved"
if /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing CLI should fail"; fi
echo "PASS: missing runtime components are rejected"
