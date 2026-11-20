# ADR-0001: Local CodeArts CLI API with an Android-owned Web workbench

- Status: Implemented as a local adapter UI
- Date: 2026-11-21

## Context

The APK must run Huawei CodeArts Agent CLI locally in Android/Bionic PRoot + Ubuntu ARM64 and provide a mobile graphical UI. The CLI-generated local OpenAPI contract identifies itself as `opencode` / `opencode api`; the running CLI's original web management page therefore presents OpenCode Desktop branding. The user does not want that UI presented as the CodeArts product UI.

Huawei Cloud's `/chat/home` Workbench is a separate cloud-hosted application; its public documentation does not describe routing its agent execution to the phone-local CLI.

## Evidence from the installed CLI contract

The user supplied the output of `codearts generate` for the exact installed CLI version. It contains:

- OpenAPI 3.1.1, `info.title = opencode`, `info.description = opencode api`, API version `1.0.0`.
- 272 path items and 337 HTTP operations.
- OpenCode-compatible endpoints for sessions, messages, providers, agents, files, events, permissions, questions, PTY, MCP and configuration.
- Huawei CodeArts extension endpoints under `/cag/*`, including model, agent, skill, codebase, memory, MCP, goal and other task features.
- `POST /session/{sessionID}/prompt_async` for asynchronous message submission.
- `GET /event` with `text/event-stream` for real-time events.
- CodeArts-specific model and agent listing endpoints at `GET /cag/model` and `GET /cag/agent`.

## Decision

- Keep the official CodeArts CLI as the only local task execution engine.
- Replace the CLI's OpenCode-branded root page in the Android WebView with a project-owned, mobile-first CodeArts local workbench.
- Intercept only GET `/`, `/index.html`, `/workbench.css` and `/workbench.js` from APK assets.
- Pass all other requests — especially session/chat APIs, CodeArts `/cag/*` extensions, SSE event streams, file APIs, PTY and WebSocket routes — through to the local CLI unchanged.
- Use the existing WebView HTTP Basic Auth callback and ephemeral server credentials. Do not expose those credentials to JavaScript.
- Keep local server bound to loopback; mDNS and LAN exposure remain disabled.
- Do not load Huawei Cloud `/chat/home` and do not describe the project-owned adapter UI as Huawei's official web source.

## Initial UI scope

- Session list/create/select and message history.
- Async prompt submission and SSE-driven message refresh; stop current session.
- Provider models plus CodeArts CAG model list.
- Standard and CAG agent list.
- Workspace file browsing and text preview.
- Pending permission requests and question prompts.

## Security boundaries

- The UI only calls the same-origin local CLI server.
- No cloud Workbench cookies or tokens are forwarded to the local CLI.
- No credentials are hard-coded in HTML/JavaScript.
- File and task operations remain governed by the CLI's own workspace trust and permission APIs.
- Only exact local static-shell routes are intercepted; API/SSE transport remains owned by the CLI.

## Acceptance criteria

- The visible UI has CodeArts local workbench branding and contains no OpenCode Desktop branding.
- Conversation and tasks use real local CodeArts CLI API responses, not mock data.
- Event streaming updates messages and pending approval/question state.
- API calls continue to use the existing ephemeral local HTTP Basic Auth.
- Android WebView stays full-screen and loopback-only.
