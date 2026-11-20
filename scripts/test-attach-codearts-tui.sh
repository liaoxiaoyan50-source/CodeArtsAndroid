#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LAUNCHER="$ROOT/app/src/main/assets/runtime/attach-codearts-tui.sh"
BOOTSTRAP="$ROOT/app/src/main/assets/runtime/bootstrap-codearts.sh"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }

mkdir -p "$TMP/rootfs/etc" "$TMP/rootfs/root/.codeartsdoer/installers" "$TMP/workspace" "$TMP/bin" "$TMP/native-lib"
printf 'ID=ubuntu\nVERSION_ID="24.04"\n' > "$TMP/rootfs/etc/os-release"
touch "$TMP/rootfs/root/.codeartsdoer/installers/codearts" "$TMP/native-lib/libproot-loader.so"
chmod +x "$TMP/rootfs/root/.codeartsdoer/installers/codearts" "$TMP/native-lib/libproot-loader.so"
cat > "$TMP/bin/proot" <<'STUB'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$PROOT_ARGS_FILE"
printf '%s\n' "$CODEARTS_SERVER_USERNAME" > "$PROOT_USERNAME_FILE"
printf '%s\n' "$CODEARTS_SERVER_PASSWORD" > "$PROOT_PASSWORD_FILE"
printf '%s\n' "$CODEARTS_ATTACH_COMMAND" > "$ATTACH_COMMAND_FILE"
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
export PROOT_BIN="$TMP/bin/proot"
export PROOT_LOADER="$TMP/native-lib/libproot-loader.so"
export ROOTFS_DIR="$TMP/rootfs"
export WORKSPACE_DIR="$TMP/workspace"
export PROOT_TMP_DIR="$TMP/proot-tmp"
export CODEARTS_SERVER_USERNAME="mobile-test-user"
export CODEARTS_SERVER_PASSWORD="mobile-test-password"
export CODEARTS_ATTACH_COMMAND="stty rows 28 cols 80; exec '/root/.codeartsdoer/installers/codearts' attach http://127.0.0.1:4096 --dir /workspace"
export PROOT_ARGS_FILE="$TMP/proot-args"
export PROOT_USERNAME_FILE="$TMP/proot-username"
export PROOT_PASSWORD_FILE="$TMP/proot-password"
export ATTACH_COMMAND_FILE="$TMP/attach-command"

/bin/sh "$LAUNCHER"
contains() { grep -Fxq -- "$1" "$PROOT_ARGS_FILE"; }
contains --link2symlink || fail "PRoot must enable link2symlink"
contains --kill-on-exit || fail "PRoot must clean up the attached TUI process"
contains -0 || fail "PRoot must enter fake-root mode"
contains -r || fail "PRoot rootfs argument missing"
contains "$ROOTFS_DIR" || fail "PRoot rootfs path missing"
contains /dev || fail "PRoot /dev bind missing"
contains /proc || fail "PRoot /proc bind missing"
contains /sys || fail "PRoot /sys bind missing"
contains "$WORKSPACE_DIR:/workspace" || fail "workspace bind mount missing"
contains /tmp/codearts-attach-entrypoint.sh || fail "attach entrypoint path missing"

GUEST_SCRIPT="$ROOTFS_DIR/tmp/codearts-attach-entrypoint.sh"
[[ -s "$GUEST_SCRIPT" ]] || fail "attach entrypoint was not copied into Ubuntu"
grep -Fq 'exec script -q -e -c "$CODEARTS_ATTACH_COMMAND" /dev/null' "$GUEST_SCRIPT" || fail "official attach TUI must run inside script(1) PTY"
grep -Fq 'CODEARTS_SERVER_USERNAME' "$GUEST_SCRIPT" || fail "server username must be inherited by the TUI"
grep -Fq 'CODEARTS_SERVER_PASSWORD' "$GUEST_SCRIPT" || fail "server password must be inherited by the TUI"
[[ "$(cat "$PROOT_USERNAME_FILE")" == "$CODEARTS_SERVER_USERNAME" ]] || fail "username not inherited"
[[ "$(cat "$PROOT_PASSWORD_FILE")" == "$CODEARTS_SERVER_PASSWORD" ]] || fail "password not inherited"
[[ "$(cat "$ATTACH_COMMAND_FILE")" == "$CODEARTS_ATTACH_COMMAND" ]] || fail "attach command not inherited"
if grep -Fq "$CODEARTS_SERVER_PASSWORD" "$GUEST_SCRIPT"; then fail "server password must not be written to the guest script"; fi
grep -Fq 'util-linux' "$BOOTSTRAP" || fail "Ubuntu bootstrap must install util-linux script(1)"
grep -Fq 'apt-get install -y --no-install-recommends util-linux' "$GUEST_SCRIPT" || fail "existing Ubuntu runtimes must provision the PTY helper on demand"
echo "PASS: official CodeArts attach launches with PTY, loopback credentials and /workspace bind"

if env -u CODEARTS_SERVER_PASSWORD /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing attach password should fail"; fi
if env -u CODEARTS_ATTACH_COMMAND /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing attach command should fail"; fi
echo "PASS: attach launcher rejects missing credentials and command"
