#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
bash -n "$ROOT/app/src/main/assets/runtime/start-codearts.sh"
bash -n "$ROOT/app/src/main/assets/runtime/attach-codearts-tui.sh"
bash -n "$ROOT/app/src/main/assets/runtime/bootstrap-codearts.sh"
bash -n "$ROOT/app/src/main/assets/runtime/bootstrap-codearts-runtime.sh"
bash -n "$ROOT/app/src/main/assets/runtime/install-ubuntu.sh"
bash -n "$ROOT/scripts/test-start-codearts.sh"
bash "$ROOT/scripts/test-attach-codearts-tui.sh"
bash -n "$ROOT/scripts/test-attach-codearts-tui.sh"
bash -n "$ROOT/scripts/prepare-proot-loader.sh"
bash -n "$ROOT/scripts/prepare-terminal-assets.sh"
bash -n "$ROOT/scripts/test-bootstrap-codearts-runtime.sh"
bash -n "$ROOT/scripts/test-github-actions.sh"
node --check "$ROOT/app/src/main/assets/codearts/codearts.js"
node --check "$ROOT/app/src/main/assets/terminal/terminal.js"
test -s "$ROOT/app/src/main/assets/terminal/xterm.js"
test -s "$ROOT/app/src/main/assets/terminal/xterm.css"
test -s "$ROOT/app/src/main/assets/terminal/xterm-LICENSE"
if grep -RniE 'opencode|open code' "$ROOT/app/src/main/assets/codearts"; then
  echo "FAIL: native CodeArts workbench assets must not contain OpenCode branding." >&2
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
echo "PASS: source validation finished; Android compilation runs on GitHub Actions."
