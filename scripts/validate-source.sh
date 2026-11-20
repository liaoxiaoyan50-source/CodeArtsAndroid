#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

bash -n "$ROOT/app/src/main/assets/runtime/start-codearts.sh"
bash -n "$ROOT/app/src/main/assets/runtime/bootstrap-codearts.sh"
bash -n "$ROOT/app/src/main/assets/runtime/bootstrap-codearts-runtime.sh"
bash -n "$ROOT/app/src/main/assets/runtime/install-ubuntu.sh"
bash -n "$ROOT/scripts/test-start-codearts.sh"
bash -n "$ROOT/scripts/prepare-proot-loader.sh"
bash -n "$ROOT/scripts/test-bootstrap-codearts-runtime.sh"
bash -n "$ROOT/scripts/test-github-actions.sh"
bash "$ROOT/scripts/test-runtime-assets.sh"
bash "$ROOT/scripts/test-local-workbench.sh"

MAIN_ACTIVITY="$ROOT/app/src/main/java/dev/codearts/mobile/MainActivity.kt"
grep -Fq 'CodeArtsLocalWebEntry.HOME_URL' "$MAIN_ACTIVITY"
if grep -Eq 'modeBar|modeButton|toggleProductMode|OfficialWorkWebPolicy|loadOfficialWorkWeb|CodeArtsAttachSession|AndroidTerminal' "$MAIN_ACTIVITY"; then
  echo "FAIL: cloud switch or terminal TUI must not remain in the local-only activity." >&2
  exit 1
fi
if grep -RniE 'devcloud.cn-north-4.huaweicloud.com/chat/home|codearts attach|xterm.js' "$ROOT/app/src/main"; then
  echo "FAIL: obsolete cloud WorkWeb or local TUI assets remain in the APK source." >&2
  exit 1
fi
if ! grep -Fq 'timeout 30s "$CLI_BIN" generate' "$ROOT/app/src/main/assets/runtime/start-codearts.sh"; then
  echo "FAIL: the installed CLI's OpenAPI contract must be exported for local UI integration." >&2
  exit 1
fi

"$ROOT/scripts/test-start-codearts.sh"
bash "$ROOT/scripts/test-bootstrap-codearts-runtime.sh"
"$ROOT/scripts/test-github-actions.sh"
python3 - "$ROOT" <<'PY'
import pathlib, sys, xml.etree.ElementTree as ET
root = pathlib.Path(sys.argv[1])
for path in (root / "app/src/main").rglob("*.xml"):
    ET.parse(path)
    print(f"XML OK: {path.relative_to(root)}")
PY
echo "PASS: local CodeArts WebView source validation completed."
