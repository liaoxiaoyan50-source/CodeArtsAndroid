# ADR-0001: Use the official local CodeArts CLI Web management page

- Status: Implemented in source; device verification pending
- Date: 2026-11-21

## Context

The APK must run the official Huawei Cloud CodeArts Agent CLI locally in Android/Bionic PRoot + Ubuntu ARM64 and show its Web management interface in Android WebView.

The official CLI supports `codearts serve`, which starts its local Web management service. This page is distinct from Huawei Cloud's hosted `/chat/home` Workbench. The APK must not substitute either a homemade dashboard or the cloud-hosted page for the CLI's local UI.

The local CLI OpenAPI schema reports `info.title = opencode` and `info.description = opencode api`. That is API contract metadata; it is not a reason for the APK to ship its own frontend or to claim the service UI is a different product.

## Decision

- Keep the official CodeArts CLI as the local runtime and task execution engine.
- Run `codearts serve --hostname 127.0.0.1 --port 4097`.
- Reserve port 4097 for CodeArtsAndroid so it does not conflict with the user's existing OpenCode instance on port 4096.
- Load `http://127.0.0.1:4097/` directly in Android WebView.
- Do not intercept the root page, UI asset paths, HTML, CSS, or JavaScript.
- Do not package a replacement workbench UI in APK assets.
- Keep the existing narrow `/pty/shells` compatibility response required by the CLI API.
- Keep ephemeral HTTP Basic Auth credentials in the Android process and do not expose them to JavaScript.
- Keep the local service loopback-only; mDNS and LAN exposure remain disabled.
- Do not load Huawei Cloud `/chat/home`.

## Security boundaries

- The WebView accepts only the loopback service origin at port 4097 for in-app navigation.
- External HTTPS links open in the system browser.
- No cloud Workbench cookies or tokens are forwarded to the local CLI.
- No credentials are hard-coded in HTML/JavaScript.
- File and task operations remain governed by the CLI's own workspace trust and permission APIs.

## Acceptance criteria

- The WebView root document and UI assets are served by the official local CodeArts CLI process.
- The APK does not contain the prior project-owned workbench UI or a static route interceptor for it.
- Requests to port 4096 are not treated as CodeArtsAndroid's local service.
- The server binds to 127.0.0.1:4097 and remains inaccessible from the LAN.
- Authentication, real agent interaction, and the full UI are verified on an Android device before declaring the build device-validated.
