#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENTRY="$ROOT/app/src/main/java/dev/codearts/mobile/CodeArtsLocalWebEntry.kt"
ACTIVITY="$ROOT/app/src/main/java/dev/codearts/mobile/MainActivity.kt"
LAUNCHER="$ROOT/app/src/main/assets/runtime/start-codearts.sh"
SERVICE="$ROOT/app/src/main/java/dev/codearts/mobile/CodeArtsRuntimeService.kt"
WORKBENCH_ASSETS="$ROOT/app/src/main/assets/workbench"
WORKBENCH_ROUTER="$ROOT/app/src/main/java/dev/codearts/mobile/CodeArtsWorkbenchRouter.kt"

for file in "$ENTRY" "$ACTIVITY" "$LAUNCHER" "$SERVICE"; do
  [[ -s "$file" ]] || { echo "FAIL: required local Web UI source missing: $file" >&2; exit 1; }
done

grep -Fq 'const val PORT = 4097' "$ENTRY"
# The WebView origin is the loopback V2 compatibility bridge; the CLI keeps 4097.
grep -Eq 'const val HOME_URL = "http://127\.0\.0\.1:(4097|4098)/"' "$ENTRY"
grep -Fq 'exec "$CLI_BIN" serve --hostname 127.0.0.1 --port 4097' "$LAUNCHER"
grep -Fq '本地 CodeArts Web 管理服务：127.0.0.1:4097' "$SERVICE"
grep -Fq 'webView.loadUrl(CodeArtsLocalWebEntry.HOME_URL)' "$ACTIVITY"
! grep -Fq 'CodeArtsWorkbenchRouter.resolve' "$ACTIVITY"
! grep -Fq 'assets.open(workbenchAsset)' "$ACTIVITY"
[[ ! -d "$WORKBENCH_ASSETS" ]] || { echo "FAIL: APK must not package a replacement workbench UI." >&2; exit 1; }
[[ ! -f "$WORKBENCH_ROUTER" ]] || { echo "FAIL: APK must not intercept the official CLI Web UI root/static assets." >&2; exit 1; }

echo "PASS: WebView loads the official CLI Web UI directly on loopback port 4097; no replacement UI is bundled."
