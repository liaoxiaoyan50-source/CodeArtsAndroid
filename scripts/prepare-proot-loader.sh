#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
URL="https://github.com/ahmed-alnassif/proot/releases/download/v26.10.08-a179d3e/proot-aarch64.zip"
EXPECTED_SHA256="d621d71fb68bf07accbada37ffc4208cf4a963eed70916ee68f848cbd9555cc3"
DEST_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
DEST="$DEST_DIR/libproot-loader.so"

command -v curl >/dev/null || { echo "curl is required" >&2; exit 2; }
command -v unzip >/dev/null || { echo "unzip is required" >&2; exit 2; }
command -v sha256sum >/dev/null || { echo "sha256sum is required" >&2; exit 2; }
command -v readelf >/dev/null || { echo "readelf is required" >&2; exit 2; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
ARCHIVE="$TMP/proot-aarch64.zip"
LOADER="$TMP/loader"

echo "Downloading pinned Android ARM64 PRoot package…"
curl --fail --location --retry 3 --retry-all-errors --connect-timeout 20 --output "$ARCHIVE" "$URL"
echo "$EXPECTED_SHA256  $ARCHIVE" | sha256sum --check -

unzip -p "$ARCHIVE" loader > "$LOADER"
test -s "$LOADER" || { echo "PRoot package has no loader binary" >&2; exit 3; }
readelf -h "$LOADER" | grep -q 'AArch64' || { echo "PRoot loader is not an AArch64 ELF" >&2; exit 3; }

mkdir -p "$DEST_DIR"
install -m 0755 "$LOADER" "$DEST"
echo "Prepared APK-extracted PRoot guest loader: $DEST"
