#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LAUNCHER="$ROOT/app/src/main/assets/runtime/bootstrap-codearts-runtime.sh"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }

mkdir -p "$TMP/rootfs/etc" "$TMP/bin" "$TMP/native-lib" "$TMP/proot-tmp"
touch "$TMP/native-lib/libproot-loader.so"
chmod +x "$TMP/native-lib/libproot-loader.so"
printf 'ID=ubuntu\nVERSION_ID="24.04"\n' > "$TMP/rootfs/etc/os-release"
printf '#!/usr/bin/env bash\necho bootstrap-test\n' > "$TMP/bootstrap-codearts.sh"
cat > "$TMP/bin/proot" <<'STUB'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$PROOT_ARGS_FILE"
printf '%s\n' "$HOME|$TMPDIR|$PROOT_TMP_DIR|$PROOT_NO_SECCOMP|$PROOT_LOADER" > "$PROOT_ENV_FILE"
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
export BOOTSTRAP_SCRIPT="$TMP/bootstrap-codearts.sh"
export PROOT_TMP_DIR="$TMP/proot-tmp"
export PROOT_ARGS_FILE="$TMP/proot-args"
export PROOT_ENV_FILE="$TMP/proot-env"

/bin/sh "$LAUNCHER"
contains() { grep -Fxq -- "$1" "$PROOT_ARGS_FILE"; }
contains --link2symlink || fail "PRoot must enable link2symlink"
contains --kill-on-exit || fail "PRoot must clean up guest processes"
contains -0 || fail "PRoot must enter fake-root mode"
contains -r || fail "PRoot rootfs argument missing"
contains "$ROOTFS_DIR" || fail "PRoot rootfs path missing"
contains /dev || fail "PRoot /dev bind missing"
contains /proc || fail "PRoot /proc bind missing"
contains /sys || fail "PRoot /sys bind missing"
contains -w || fail "guest working directory option missing"
contains /root || fail "bootstrap working directory must be /root"
contains /bin/bash || fail "bootstrap must run with guest bash"
contains /tmp/codearts-bootstrap.sh || fail "bootstrap script path missing"
[[ -s "$ROOTFS_DIR/tmp/codearts-bootstrap.sh" ]] || fail "bootstrap script was not copied into guest rootfs"
grep -q 'bootstrap-test' "$ROOTFS_DIR/tmp/codearts-bootstrap.sh" || fail "copied bootstrap content differs"
grep -Fq '/root|/tmp|' "$PROOT_ENV_FILE" || fail "guest HOME/TMPDIR not configured"
grep -Fq '|1|' "$PROOT_ENV_FILE" || fail "PROOT_NO_SECCOMP must be enabled"
grep -Fq "$PROOT_LOADER" "$PROOT_ENV_FILE" || fail "PRoot loader path must be exported"
echo "PASS: runtime bootstrap is copied into Ubuntu and invoked with Android PRoot"

if PROOT_BIN="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing PRoot should fail"; fi
if SYSTEM_LINKER64="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing system linker should fail"; fi
if BOOTSTRAP_SCRIPT="$TMP/missing.sh" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing bootstrap script should fail"; fi
if PROOT_LOADER="$TMP/bin/missing" /bin/sh "$LAUNCHER" >/dev/null 2>&1; then fail "missing PRoot loader should fail"; fi
echo "PASS: bootstrap refuses missing runtime inputs"
