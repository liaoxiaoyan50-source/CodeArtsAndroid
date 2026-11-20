#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ASSET_DIR="$ROOT/app/src/main/assets/terminal"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT
mkdir -p "$ASSET_DIR"

npm pack @xterm/xterm@5.5.0 --pack-destination "$TMP_DIR" >/dev/null
ARCHIVE="$(find "$TMP_DIR" -maxdepth 1 -type f -name '*.tgz' -print -quit)"
test -n "$ARCHIVE"
tar -xzf "$ARCHIVE" -C "$TMP_DIR"
test -s "$TMP_DIR/package/lib/xterm.js"
test -s "$TMP_DIR/package/css/xterm.css"
test -s "$TMP_DIR/package/LICENSE"
install -m 0644 "$TMP_DIR/package/lib/xterm.js" "$ASSET_DIR/xterm.js"
install -m 0644 "$TMP_DIR/package/css/xterm.css" "$ASSET_DIR/xterm.css"
install -m 0644 "$TMP_DIR/package/LICENSE" "$ASSET_DIR/xterm-LICENSE"
echo "Prepared pinned xterm.js 5.5.0 assets."
