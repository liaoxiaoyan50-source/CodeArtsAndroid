# ADR-0001: Official CodeArts WorkWeb and local CLI modes

- Status: Accepted; dual entry points implemented
- Date: 2026-11-20

## Context

The APK must present Huawei's official CodeArts WorkWeb while retaining the user's separate requirement to run the Huawei CodeArts Agent CLI locally inside Android/Bionic PRoot + Ubuntu ARM64.

These are different interfaces and execution locations.

## Evidence

The official WorkWeb page at:

`https://devcloud.cn-north-4.huaweicloud.com/chat/home`

is a Huawei DevCloud-hosted web application using Huawei Cloud web login/session state and cloud APIs.

Huawei's current CLI guide documents a separate local contract:

- `codearts serve` starts a headless local server, defaulting to `127.0.0.1:4096`.
- `codearts attach <url>` connects a CLI TUI client to a running server and accepts server credentials, `--continue`, `--session`, and `--fork`.
- `codearts generate` exports the local server's OpenAPI document and JavaScript SDK examples.
- The CLI TUI supports slash commands such as `/help`, `/sessions`, `/models`, `/agents`, and `/mcps`.

Official CLI references:
- https://support.huaweicloud.com/usermanual-cli/codeartsagent_cli_0034.html
- https://support.huaweicloud.com/usermanual-cli/codeartsagent_cli_0014.html

## Decision

The APK exposes two explicit modes.

### 1. Official WorkWeb (default)

- Load Huawei's official `/chat/home` page directly in Android WebView.
- Keep Huawei-owned HTTPS login/navigation inside WebView.
- Preserve the Huawei Cloud cookie and embedded login flow.
- Remove the local JavaScript terminal bridge before navigating to cloud content.

### 2. Local CodeArts TUI (on demand)

- Start the official CLI's headless `codearts serve` in the persistent Android foreground service.
- Generate ephemeral server username/password credentials in the Android app process and pass them only to the local PRoot processes.
- Start a second PRoot process for the official `codearts attach http://127.0.0.1:4096 --dir /workspace` client.
- Use util-linux `script(1)` to allocate a pseudo-terminal for the TUI.
- Render the PTY stream with bundled xterm.js in an APK-owned local WebView page.
- Forward touch-keyboard input from xterm.js to the attach process stdin.
- Keep the local WebView JavaScript bridge enabled only for the APK-owned terminal page; remove it before leaving that page.

The attach command receives server credentials through `CODEARTS_SERVER_USERNAME` and `CODEARTS_SERVER_PASSWORD` environment variables, not command-line arguments. The local server continues to bind only to loopback.

## Security boundaries

- No JavaScript bridge is exposed to the Huawei Cloud WorkWeb page.
- No remote page is allowed to call the local terminal bridge.
- The CLI service remains bound to `127.0.0.1`; do not enable mDNS or LAN/public access.
- CLI AK/SK remain encrypted with Android Keystore.
- Local server credentials are ephemeral and redacted from logs.

## Acceptance criteria

- APK startup shows official Huawei WorkWeb.
- Entering local mode installs/checks the runtime, starts `codearts serve`, and opens the official CLI TUI through `codearts attach`.
- TUI input/output round-trips through a real PTY (not plain pipe mode).
- The local workspace path is `/workspace`.
- Returning to official WorkWeb closes the attach TUI and removes the JavaScript bridge, while the explicitly managed foreground CLI service remains available.
- Unit tests cover attach command construction and terminal asset routing.
- Real-device acceptance still covers PTY sizing, keyboard/IME behavior, touch selection, Huawei WorkWeb authentication, and local TUI interaction.
