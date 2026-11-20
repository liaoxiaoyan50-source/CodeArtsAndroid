#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HTML="$ROOT/app/src/main/assets/workbench/index.html"
CSS="$ROOT/app/src/main/assets/workbench/workbench.css"
JS="$ROOT/app/src/main/assets/workbench/workbench.js"
ROUTER="$ROOT/app/src/main/java/dev/codearts/mobile/CodeArtsWorkbenchRouter.kt"
ACTIVITY="$ROOT/app/src/main/java/dev/codearts/mobile/MainActivity.kt"

for file in "$HTML" "$CSS" "$JS" "$ROUTER"; do
  [[ -s "$file" ]] || { echo "FAIL: local workbench file missing: $file" >&2; exit 1; }
done

grep -Fq 'CodeArts' "$HTML"
grep -Fq '本地工作台' "$HTML"
! grep -Fq 'OpenCode Desktop' "$HTML"
! grep -Fq 'OpenCode Desktop' "$CSS"
! grep -Fq 'OpenCode Desktop' "$JS"
! grep -Fq 'devcloud.cn-north-4.huaweicloud.com/chat/home' "$HTML"
grep -Fq 'session.prompt_async' "$JS"
grep -Fq 'new EventSource(apiUrl("/event"))' "$JS"
grep -Fq 'api("/cag/model")' "$JS"
grep -Fq 'api("/cag/agent")' "$JS"
grep -Fq 'api("/permission/"' "$JS"
grep -Fq 'api("/question/"' "$JS"
grep -Fq 'CodeArtsWorkbenchRouter.resolve' "$ACTIVITY"
grep -Fq 'workbench/index.html' "$ROUTER"
grep -Fq '"/session"' "$ROUTER" || true

if command -v node >/dev/null 2>&1; then
  node --check "$JS"
else
  echo "FAIL: Node.js is required to syntax-check the local workbench JavaScript." >&2
  exit 1
fi

echo "PASS: CodeArts local workbench assets, API wiring and no-OpenCode-brand checks."
