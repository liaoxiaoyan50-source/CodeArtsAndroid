# ADR-0001: Official CodeArts WorkWeb and local CLI modes

- Status: Accepted for the current Android wrapper iteration
- Date: 2026-11-20
- Branch: `investigate/official-codearts-workweb`

## Context

The user supplied the official Huawei CodeArts WorkWeb URL:

`https://devcloud.cn-north-4.huaweicloud.com/chat/home`

The APK must use the official web experience instead of presenting the Android-owned API Explorer as if it were the official product. The project also retains the user's requirement to package and run the official CodeArts CLI locally inside Android/Bionic PRoot + Ubuntu ARM64.

These requirements describe two interfaces that are not currently proven to interoperate.

## Evidence

The unauthenticated WorkWeb page identifies itself as CodeArts and loads a Huawei-hosted frontend bundle. Its login flow uses the Huawei Cloud web session (including the `cftk` cookie marker); the inspected chat bundle includes a cloud API route under `/codebaseservice/v1/cloudagent`.

Huawei's CLI guide documents a separate local contract:

- `codearts serve` starts a headless local server, by default on `127.0.0.1:4096`.
- `codearts attach <url>` connects a CLI client to a running CLI server.
- `codearts generate` exports the local server's OpenAPI document and JavaScript SDK examples.

The authenticated WorkWeb API surface has not been fully inspected, and the local CLI OpenAPI output has not yet been captured from the user's actual installed runtime. Therefore, no route-by-route compatibility claim is justified.

## Decision

The APK will expose two explicit modes:

1. **Official WorkWeb (default):** load the exact Huawei Cloud URL in Android WebView. Preserve the web login/session flow. Keep Huawei-owned HTTPS navigation inside the WebView and send unrelated HTTPS links to the system browser.
2. **Local CodeArts CLI (on demand):** provision and start the official CLI inside the Android PRoot + Ubuntu runtime. Show local installation/service state and logs. Do not automatically load the old custom API Explorer as a purported official UI.

The UI must disclose that WorkWeb runs against Huawei Cloud and the local CLI service runs inside the phone. The presence of both modes does not mean requests are connected.

## WebView requirements

- JavaScript and DOM Storage enabled for the official WorkWeb application.
- First-party cookies enabled; third-party cookies enabled for the embedded Huawei Cloud login flow.
- File chooser support retained for WorkWeb file-upload controls.
- TLS errors are rejected; HTTPS links outside Huawei-owned navigation domains are opened externally.
- No broad SSL bypass, JavaScript bridge exposing local file access, or general-purpose interception of cloud API calls.

## Follow-up integration gate

Do not implement an API adapter by guessing. Before connecting WorkWeb to local CLI:

- Capture a complete, authorized WorkWeb request trace with cookies, tokens, personal data, and secret payloads redacted.
- Capture the installed local CLI version and complete `codearts generate` output.
- Compare authentication, request/response schemas, streaming, tool invocation, file handling, and task lifecycle route by route.
- Prefer a Huawei-supported local endpoint/attach mechanism if one exists.
- Until that proof exists, keep cloud and local execution visibly separate.

## Acceptance criteria for this iteration

- App launch displays the official WorkWeb URL without first requiring local runtime installation or CLI credentials.
- The local CLI can be entered from a dedicated in-app switch and provisioned independently.
- Returning to WorkWeb remains possible while the local install/start process is running.
- A successfully started local CLI is shown as a local runtime status, not as the bundled custom Dashboard.
- Unit tests cover the Huawei HTTPS navigation allowlist and reject look-alike domains and cleartext HTTP.
