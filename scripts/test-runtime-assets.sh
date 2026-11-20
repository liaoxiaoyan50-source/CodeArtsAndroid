#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LAYOUT="$ROOT/app/src/main/java/dev/codearts/mobile/RuntimeLayout.kt"
# Every runtime asset copied at launch must exist in the APK asset tree.
while IFS= read -r asset; do
  [[ -n "$asset" ]] || continue
  test -f "$ROOT/app/src/main/assets/$asset" || {
    echo "FAIL: RuntimeLayout copies missing APK asset: $asset" >&2
    exit 1
  }
done < <(sed -n 's/.*copyAssetIfChanged(context, "\([^"]*\)",.*/\1/p' "$LAYOUT")
if grep -Fq 'attach-codearts-tui.sh' "$LAYOUT"; then
  echo "FAIL: removed TUI asset is still referenced at startup." >&2
  exit 1
fi
echo "PASS: all RuntimeLayout copied assets exist."
