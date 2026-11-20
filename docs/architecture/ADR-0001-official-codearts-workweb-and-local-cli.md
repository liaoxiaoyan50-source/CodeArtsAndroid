# ADR-0001: Separate Huawei Cloud WorkWeb from the local CodeArts CLI UI

- Status: Reconciled with the current product behavior
- Date: 2026-11-21

## Context

The Android product must run Huawei CodeArts Agent CLI locally in Android/Bionic PRoot + Ubuntu ARM64. The user wants a graphical WebView experience, and specifically does not want the local page branded as OpenCode to be represented as the Huawei Cloud CodeArts Workbench.

## Verified product distinction

Huawei publishes two distinct products/deployment forms:

1. **Huawei Cloud CodeArts Web Workbench** at `https://devcloud.cn-north-4.huaweicloud.com/chat/home`. It is a cloud-hosted workbench.
2. **CodeArts Agent CLI local service**. `codearts serve` is documented as a headless local server; its local Web management page/MCP entry is described through the optional mDNS `.local` route. The current installed local service page identifies itself as OpenCode Desktop v1.19.6.

Huawei's desktop/web guide describes separate feature sets. In the desktop task-creation procedure, users can select a workspace or open a local folder. The web task-creation procedure does not include that local-folder selection step. Public documentation does not describe a supported setting to route the cloud Workbench's Agent execution to a user's phone-local CodeArts CLI server.

CLI documentation:
- https://support.huaweicloud.com/usermanual-cli/codeartsagent_cli_0034.html

Desktop/web documentation:
- https://support.huaweicloud.com/usermanual-codeartsdesktop/desktop_0001.html
- https://support.huaweicloud.com/usermanual-codeartsdesktop/desktop_0007.html

## Decision

- Keep the APK's execution engine local: official CodeArts CLI inside PRoot + Ubuntu.
- Do not load the cloud Workbench and claim that its tasks execute locally.
- Do not label the CLI's OpenCode-derived local management page as Huawei's official CodeArts Workbench.
- Before implementing a local graphical front end, obtain the exact OpenAPI document from the installed CLI with `codearts generate`.
- Build against the actual local API contract. The resulting Android front end may follow CodeArts interaction/visual patterns, but it must be identified as an Android local adapter, not Huawei's official web app.

## Interface contract acquisition

The CLI's `codearts generate` command prints the local service OpenAPI document and JavaScript SDK examples. The app exports it asynchronously at startup, caches it by CLI version, and shares a sanitized copy in Downloads. Example/default payloads are removed; current AK/SK and server credentials are redacted before the shared copy is written.

## Security boundaries

- Local CLI service remains bound to `127.0.0.1:4096`; mDNS and LAN exposure stay disabled.
- Do not allow the cloud Workbench page to access local service credentials or APIs.
- Do not forward Huawei Cloud cookies/tokens to the local CLI.
- Do not infer compatibility from matching URL paths or from the OpenCode-derived UI.
- Compare actual request/response schemas, streaming behavior, file operations and task lifecycle before implementing any adapter.

## Acceptance criteria for the next local UI iteration

- The UI does not display OpenCode branding.
- Chat, sessions, task lifecycle, model/provider metadata and file operations are driven by actual local CodeArts OpenAPI operations.
- No stubbed or fabricated API responses.
- AK/SK and server credentials never enter shared exports or logs.
- Local server remains loopback-only.
- Any CodeArts-inspired custom UI is clearly identified as this Android project's local adapter, not official Huawei web source.
