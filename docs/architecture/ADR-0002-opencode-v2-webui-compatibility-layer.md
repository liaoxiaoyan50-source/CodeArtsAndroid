# ADR-0002: Upgrade the embedded Web UI to OpenCode V2 while keeping CodeArts CLI

- Status: In progress
- Date: 2026-11-30
- Target upstream UI release: OpenCode V2 v2.4.2 (tag `fc31a485317970bcf6be7b431a9830aaef875731`)

## Goal

Replace the current OpenCode V1-derived Web UI with the upstream OpenCode V2 Web UI, while retaining the official Huawei CodeArts CLI as the agent/task engine inside Ubuntu 24.04 ARM64 + Android PRoot. The APK must not install or execute the OpenCode V2 backend/CLI as a replacement for CodeArts.

## Verified compatibility issue

- CodeArts CLI's local server currently exposes the V1 OpenCode-style API at the loopback origin (port 4097), plus Huawei CodeArts-specific API routes.
- The collected CodeArts local OpenAPI contract contains 272 paths and a mixture of common V1 routes, CodeArts CAG/session/model/tool endpoints, and legacy integrations.
- OpenCode V2's upstream OpenAPI contains 118 paths under the `/api` namespace. The V1-to-V2 migration guide explicitly describes the server API and clients as breaking changes.
- Therefore, V2 static assets cannot be substituted directly on the CodeArts V1 API server and expected to work. A compatibility adapter is required.

## Proposed architecture

Android WebView (pinned V2 frontend assets bundled locally)
  -> loopback-only Android compatibility service
  -> explicit V2 API translation
  -> authenticated CodeArts CLI V1 API at 127.0.0.1:4097
  -> official CodeArts CLI + Ubuntu/PRoot runtime

Keep WebUI and CodeArts CLI ports separate. Do not expose the adapter or CodeArts server to the LAN. Keep Basic Auth credentials ephemeral and never expose AK/SK to the frontend.

## Adapter scope, staged

### Stage 1: Core UI (required for first V2 preview)

### Implemented first increment

The transport-independent `OpenCodeV2RouteTranslator` and JUnit tests now define an explicit initial route allowlist:

- `GET /api/health` -> `GET /global/health`.
- Session list/create/status, get/update/delete, message history/detail, prompt, abort, fork, diff, children, todo, command, and permission reply routes.
- `POST /api/session/{id}/prompt` -> CodeArts V1 `POST /session/{id}/prompt_async`; prompt input must contain a `parts` array.
- Agent/provider read routes, with V2 `location[directory]` normalized to V1 `directory`.
- File list/content/status and file/symbol search routes.

Session creation converts `location.directory` from the V2 JSON body to the V1 `directory` query parameter. The translator rejects malformed or relative workspace paths, conflicting directory values, unsupported location fields, and unlisted routes.

`GET /api/event` is intentionally rejected with 501 in this increment: V2 event envelopes are not V1 SSE events and must not be passed through unchanged. Response envelope/session-shape translation and live HTTP server wiring remain follow-up work; this is a tested route-translation core, not yet an operational V2 WebUI adapter.

- Server info/health and configuration discovery
- Provider/model listing and selection
- Projects, agents, session list/create/update/delete
- Session message history and prompt streaming
- Abort/interrupt and session status
- Permission request/list/reply
- File list/read/status and search
- VCS status/diff
- Event/SSE translation and reconnect behavior

### Stage 2: Interactive capabilities

- PTY lifecycle, WebSocket stream and terminal input/output
- MCP list/connect/disconnect
- Commands, skills, settings
- Session fork/revert, message parts and diff review
- File upload and attachment flow

### Stage 3: CodeArts-specific extensions

- Preserve CodeArts CAG endpoints and capabilities where the V2 UI has no equivalent.
- Do not silently drop Huawei-specific workflows such as codebase indexing, agent-team features, and CodeArts integration commands.
- Add a separate capability surface or UI entry points only after the core V2 UI works; do not fork the upstream UI unnecessarily.

## Security and transport requirements

- Adapter listens only on 127.0.0.1 and uses a dedicated port, not 4096 or CodeArts 4097.
- Browser requests are scoped to the adapter origin; adapter injects CodeArts V1 Basic Auth server-side.
- No CodeArts AK/SK, Basic Auth password, or adapter credential is passed to JavaScript, localStorage, logs, or URLs.
- Enforce request size limits, strict route allowlists, origin checks, and WebSocket authentication.
- SSE and PTY WebSocket flows must be tested for reconnect, cancellation, backgrounding, and Android keyboard behavior.

## Migration strategy

1. Pin upstream V2 UI source/version and build reproducible local assets; verify mobile responsive layout.
2. Build a tested route/schema mapping from the installed CodeArts OpenAPI contract and upstream V2 OpenAPI.
3. Implement Stage 1 adapter endpoints and deterministic fixture tests before connecting to the live CodeArts service.
4. Validate sessions, streaming, permission requests, model/provider setup, files, VCS, and workspace trust on-device.
5. Add Stage 2 capabilities and CodeArts-specific extension handling.
6. Keep the V1 Web UI available as rollback until V2 preview passes the device test matrix; then make V2 the default.

## Acceptance criteria

- The WebView renders upstream OpenCode V2 UI, not the V1 bundle or a project-owned replacement frontend.
- CodeArts CLI remains the backend and actual command/agent execution engine.
- Core UI actions map to CodeArts CLI endpoints and pass tests; unsupported V2 features report explicit unsupported capability instead of failing silently.
- SSE and PTY/WebSocket streams work on Android WebView.
- No cloud WorkWeb login, OpenCode V2 CLI backend, or provider replacement is introduced.
- Startup time and memory are measured on the user's Android 15 ARM64 device before and after migration.
