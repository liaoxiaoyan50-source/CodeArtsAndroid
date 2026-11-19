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
export PROOT_ARGS_FILE="$TMP/args" PROOT_USERNAME_FILE="$TMP/username" PROOT_PASSWORD_FILE="$TMP/password" PROOT_HOST_ENV_FILE="$TMP/host-env"
export PROOT_BIN="$TMP/bin/proot" PROOT_LOADER="$TMP/native-lib/libproot-loader.so" ROOTFS_DIR="$TMP/rootfs" WORKSPACE_DIR="$TMP/workspace"
export CODEARTS_SERVER_USERNAME=mobile-test-user CODEARTS_SERVER_PASSWORD=mobile-test-password

/bin/sh "$LAUNCHER"
contains() { grep -Fxq -- "$1" "$PROOT_ARGS_FILE"; }
contains /bin/bash || fail "guest diagnostics entrypoint must run inside Ubuntu bash"
contains /tmp/codearts-serve-entrypoint.sh || fail "guest entrypoint path missing"
[[ -s "$TMP/rootfs/tmp/codearts-serve-entrypoint.sh" ]] || fail "guest entrypoint not written into Ubuntu rootfs"
grep -Fq 'USERPROFILE=/root' "$TMP/rootfs/tmp/codearts-serve-entrypoint.sh" || fail "guest USERPROFILE must be explicit"
grep -Fq 'settings_file=$SETTINGS_FILE' "$TMP/rootfs/tmp/codearts-serve-entrypoint.sh" || fail "guest settings path must be logged"
grep -Fq 'exec "$HOME/.codeartsdoer/installers/codearts" serve' "$TMP/rootfs/tmp/codearts-serve-entrypoint.sh" || fail "official CLI must be exec'd after preflight"
contains /bin/bash || fail "guest diagnostics entrypoint must run inside Ubuntu bash"
contains /tmp/codearts-serve-entrypoint.sh || fail "guest entrypoint path missing"
grep -Fq 'serve --hostname 127.0.0.1 --port 4096' "$TMP/rootfs/tmp/codearts-serve-entrypoint.sh" || fail "CLI serve args missing from guest entrypoint"
contains --hostname || fail "hostname option missing"
contains 127.0.0.1 || fail "must bind to loopback only"
contains --port || fail "port option missing"
contains 4096 || fail "default port must be 4096"
contains --kill-on-exit || fail "PRoot descendants must be cleaned up"
contains "$TMP/workspace:/workspace" || fail "workspace bind mount missing"
! grep -Fq -- "0.0.0.0" "$PROOT_ARGS_FILE" || fail "wildcard bind forbidden"
[[ "$(cat "$PROOT_USERNAME_FILE")" == "$CODEARTS_SERVER_USERNAME" ]] || fail "username not inherited"
[[ "$(cat "$PROOT_PASSWORD_FILE")" == "$CODEARTS_SERVER_PASSWORD" ]] || fail "password not inherited"
[[ "$(cat "$PROOT_HOST_ENV_FILE")" == "$HOME|$USERPROFILE|$USER|$LOGNAME" ]] || fail "host identity variables not exported"
echo "PASS: server starts on loopback, maps workspace and receives session credentials"

if PROOT_BIN="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing PRoot should fail"; fi
if SYSTEM_LINKER64="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing system linker should fail"; fi
if PROOT_LOADER="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing PRoot loader should fail"; fi
if env -u CODEARTS_SERVER_PASSWORD /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing password should fail"; fi
mv "$TMP/rootfs/root/.codeartsdoer/installers/codearts" "$TMP/codearts.saved"
if /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing CLI should fail"; fi
echo "PASS: missing runtime components are rejected"
