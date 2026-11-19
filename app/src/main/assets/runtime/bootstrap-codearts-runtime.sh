#!/system/bin/sh
# Copy the official CLI bootstrap into the guest and execute it through Android PRoot.
set -eu

: "${PROOT_BIN:?PROOT_BIN is required}"
SYSTEM_LINKER64="${SYSTEM_LINKER64:-/system/bin/linker64}"
: "${ROOTFS_DIR:?ROOTFS_DIR is required}"
: "${PROOT_LOADER:?PROOT_LOADER is required}"
: "${BOOTSTRAP_SCRIPT:?BOOTSTRAP_SCRIPT is required}"
: "${PROOT_TMP_DIR:?PROOT_TMP_DIR is required}"

[ -x "$PROOT_BIN" ] || { echo "PRoot missing or not executable: $PROOT_BIN" >&2; exit 30; }
[ -x "$SYSTEM_LINKER64" ] || { echo "Android system linker64 missing or not executable: $SYSTEM_LINKER64" >&2; exit 34; }
[ -x "$PROOT_LOADER" ] || { echo "PRoot loader missing or not executable: $PROOT_LOADER" >&2; exit 33; }
[ -f "$ROOTFS_DIR/etc/os-release" ] || { echo "Ubuntu rootfs incomplete: $ROOTFS_DIR" >&2; exit 31; }
[ -f "$BOOTSTRAP_SCRIPT" ] || { echo "CodeArts bootstrap script missing: $BOOTSTRAP_SCRIPT" >&2; exit 32; }

mkdir -p "$ROOTFS_DIR/tmp" "$PROOT_TMP_DIR"
cp "$BOOTSTRAP_SCRIPT" "$ROOTFS_DIR/tmp/codearts-bootstrap.sh"
chmod 700 "$ROOTFS_DIR/tmp/codearts-bootstrap.sh"

export HOME=/root
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color TMPDIR=/tmp
export PROOT_NO_SECCOMP=1
export PROOT_LOADER

exec "$SYSTEM_LINKER64" "$PROOT_BIN" \
  --link2symlink --kill-on-exit -0 -r "$ROOTFS_DIR" \
  -b /dev -b /proc -b /sys \
  -w /root /bin/bash /tmp/codearts-bootstrap.sh
