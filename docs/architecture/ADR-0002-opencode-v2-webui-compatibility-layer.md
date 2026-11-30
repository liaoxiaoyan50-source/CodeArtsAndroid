# ADR-0002: Keep the original CodeArts Web UI with a V2 API boundary

- Status: In progress
- Date: 2026-11-30
- Target protocol contract: OpenCode V2.4.2 (tag `fc31a485317970bcf6be7b431a9830aaef875731`)

## Goal

Keep the Web UI supplied by the installed Huawei CodeArts CLI: preserve its current page structure, styling, and interaction model rather than replacing it with the upstream OpenCode V2 Web UI. Make the browser-facing API contract OpenCode V2.4.2, while retaining the official CodeArts CLI as the only agent/task execution backend inside Ubuntu 24.04 ARM64 + Android PRoot.

This does **not** mean the existing Web UI already speaks V2. The current app loads the CLI root page at `http://127.0.0.1:4097/`, and the installed CLI exposes a V1-style API. Keeping the existing UI appearance while changing its protocol requires updating or shimming its API client so that core browser calls use V2 routes and schemas.

## Verified compatibility issue

- CodeArts CLI serves its Web UI and local V1-style API from the loopback origin on port 4097, plus Huawei CodeArts-specific routes.
- The exported CodeArts local OpenAPI contract contains 272 paths and 337 HTTP operations, including common V1 routes and CAG extensions.
- OpenCode V2.4.2 uses the `/api` namespace and has breaking request/response changes relative to the CodeArts V1-style API.
- Therefore, simply changing the WebView URL or proxying the old requests does not make the existing UI a V2 client. The original UI's API client must be adapted, while its page presentation is kept intact.

## Target architecture

Android WebView
  -> loopback-only compatibility origin (dedicated port, not 4096 or 4097)
  -> original CodeArts Web UI assets, proxied from the installed CLI
  -> V2-facing API client/shim and explicit V2 request/response/SSE boundary
  -> V2-to-V1 protocol adapter
  -> authenticated CodeArts CLI V1 API at 127.0.0.1:4097
  -> official CodeArts CLI + Ubuntu/PRoot runtime

The original CodeArts HTML/CSS and UI interactions remain the presentation baseline. The API client layer may need a narrowly scoped patch or shim to emit V2 requests; do not swap in the upstream OpenCode V2 UI bundle. Keep the CodeArts CLI's own V1 API private behind the adapter. Do not expose either loopback service to the LAN.

## Adapter scope, staged

### Stage 1: Core protocol contract

#### Implemented request-translation increment

The fixed V2.4.2 contract was checked against the pinned upstream OpenAPI document at `fc31a485317970bcf6be7b431a9830aaef875731`. The pinned API uses `GET /api/info`, not `/api/health`; prompt bodies use `text`, not V1 `parts`; interruption is `/interrupt`; and permission replies use `/permission/{requestID}/reply`.

The transport-independent `OpenCodeV2RouteTranslator` implements these request-side transformations:

- `GET /api/session` -> V1 `GET /session`, preserving supported list query values.
- `POST /api/session` -> V1 `POST /session?directory=...`; move `location.directory` from the V2 JSON body into the V1 query. Child sessions inherit their parent location. Map supported `agent`, `model`, `metadata` and permission rules; reject unmapped fields.
- `POST /api/session/{sessionID}/prompt` -> V1 `POST /session/{sessionID}/prompt_async`; convert text-only V2 input into V1 `parts: [{ type: "text", text }]` and rename `id` to `messageID`. Attachments, agents, skills, metadata and delivery options are rejected until translated.
- `POST /api/session/{sessionID}/interrupt` -> V1 `POST /session/{sessionID}/abort`; reject unsupported V2 resume queries.
- `POST /api/session/{sessionID}/permission/{requestID}/reply` -> V1 `POST /session/{sessionID}/permissions/{requestID}`; convert `decision` to `response`.
- V2 agent/provider list requests normalize `location[directory]` to V1 `directory`. Detail routes are rejected because the verified V1 contract has no corresponding detail endpoint.
- Restrict session-list and message-history filters to V1 equivalents. Unsupported cursor, ordering, type and other filters are explicitly rejected.
- Route `GET /api/event` to V1 `GET /event`; reject V2 event type filters the legacy endpoint cannot honor.
- Keep `/api/info` unsupported until the adapter can synthesize a truthful V2 runtime identity/configuration response.

#### Implemented response-translation increment

`OpenCodeV2ResponseTranslator` and JUnit fixtures cover the currently supported V1 session/message response shapes:

- V1 session detail/create objects become V2 `{ data: Session.Info }` envelopes.
- V1 session-list arrays become V2 `{ data, cursor }`; cursor values are null because V1 uses offset/limit rather than V2 opaque cursors.
- Normalize session `directory` to `location.directory`, `permission` to `permissions`, omit V1-only `slug/version`, and populate required zero cost/token defaults when V1 omits them.
- Convert V1 message-history `{ info, parts }` envelopes for text-only user messages and assistant text/reasoning content.
- Reject attachments, assistant tool parts, malformed response objects and unsupported response families instead of silently dropping message content.
- Provider/Agent responses, server info, prompt enqueue responses, cursor pagination and other V2 response shapes remain unsupported. Non-empty V1 session revert diffs are rejected because V2 represents reverted files structurally.

#### Implemented SSE event-translation increment

`OpenCodeV2SseTranslator` converts complete V1 SSE frames from `{ id, type, properties }` into V2 `{ id, created, type, data }` envelopes for an explicit allowlist of known ephemeral event types. Since V1 omits the original event timestamp, `created` is the adapter receive time.

The V1 stream omits aggregate ID, sequence and version fields required by V2 durable events. The translator rejects durable and unknown event types rather than fabricating those fields. It maps legacy instance disposal to `global.disposed`, converts the legacy JSON heartbeat event to a V2 SSE heartbeat comment, ignores existing SSE comment heartbeats, and rejects V2 event-type filters that V1 cannot apply.

#### Not yet a live adapter

The code currently consists of transport-independent request, response and complete-frame translators with deterministic unit tests. It does not yet provide:

- a loopback HTTP reverse proxy for the original CLI Web UI assets;
- a safe way to update/shim the original UI API client so browser calls use V2 while preserving the existing UI presentation;
- request/response dispatch wiring and streaming chunk buffering/backpressure;
- server-side Basic Auth injection;
- a complete V2 server-info, provider/agent/model and prompt enqueue response surface;
- WebView origin switch or Android device validation.

Do not claim that the original page currently communicates through V2 until browser-network tests prove its core calls use the V2 contract. Keep the current direct-to-CLI Web UI working as the rollback path throughout this work.

### Stage 2: Interactive capabilities

- PTY lifecycle, WebSocket stream and terminal input/output
- MCP list/connect/disconnect
- Commands, skills, settings
- Session fork/revert, message parts and diff review
- File upload and attachment flow

### Stage 3: CodeArts-specific extensions

- Preserve CodeArts CAG endpoints and capabilities where the V2 protocol has no equivalent.
- Do not silently drop Huawei-specific workflows such as codebase indexing, agent-team features and CodeArts integration commands.
- Keep these extensions behind an explicit capability surface; avoid forking the original UI unnecessarily.

## Security and transport requirements

- The adapter and proxied origin listen only on 127.0.0.1; use a dedicated port, not 4096 or CodeArts 4097.
- Browser requests are scoped to the adapter origin; the adapter injects CodeArts V1 Basic Auth server-side.
- No CodeArts AK/SK, Basic Auth password or adapter credential is passed to JavaScript, localStorage, logs or URLs.
- Enforce request size limits, strict route allowlists, origin checks and WebSocket authentication.
- SSE and PTY WebSocket flows must be tested for reconnect, cancellation, backgrounding and Android keyboard behavior.

## Migration strategy

1. Inspect the existing CLI-served HTML/JS and determine how its API client can be redirected to V2 without replacing its UI or silently patching unrelated behavior.
2. Pin the original CLI UI asset/runtime assumptions and the upstream V2.4.2 protocol contract.
3. Complete tested request, response and SSE mappings against the installed CodeArts OpenAPI contract and pinned V2 OpenAPI.
4. Implement the loopback reverse proxy/API adapter and switch the WebView only after source-origin, authentication and streaming checks pass.
5. Validate sessions, prompts, streaming, permission requests, provider/model setup, files, VCS and workspace trust on-device.
6. Retain the original direct-to-CLI WebView path as rollback until the adapter path passes the device test matrix.

## Acceptance criteria

- The visible Web UI remains the original CodeArts CLI Web UI presentation; no upstream OpenCode V2 Web UI bundle replaces it.
- Core browser API calls use the pinned OpenCode V2.4.2 routes, request bodies, response envelopes and SSE frames.
- The compatibility adapter converts supported V2 calls to the installed CodeArts CLI V1 API; CodeArts CLI remains the only agent/task execution backend.
- Unsupported V2 capabilities report explicit errors rather than silently losing data.
- SSE and PTY/WebSocket streams work on Android WebView.
- No OpenCode V2 backend/CLI, cloud login or provider replacement is introduced.
- Startup time and memory are measured on the user's Android 15 ARM64 device before and after the WebView change.
