#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORKFLOW="$ROOT/.github/workflows/android-build.yml"
grep -Fq 'workflow_dispatch:' "$WORKFLOW"
grep -Fq 'push:' "$WORKFLOW"
grep -Fq 'gradle-version: "8.9"' "$WORKFLOW" || grep -Fq "gradle-version: '8.9'" "$WORKFLOW"
grep -Fq 'java-version: "17"' "$WORKFLOW"
grep -Fq 'platforms;android-35' "$WORKFLOW"
grep -Fq ':app:testDebugUnitTest' "$WORKFLOW"
grep -Fq ':app:assembleDebug' "$WORKFLOW"
grep -Fq 'actions/upload-artifact@v4' "$WORKFLOW"
grep -Fq 'app/build/outputs/apk/debug/app-debug.apk' "$WORKFLOW"
echo "PASS: cloud workflow validates, tests, builds and uploads APK"
