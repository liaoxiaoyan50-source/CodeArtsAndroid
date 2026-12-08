# Adapter increment: transport-independent dispatch and SSE framing

Date: 2026-12-08
Related: ADR-0002, PR #12

## What landed

- `OpenCodeV2Dispatcher` connects the V2 request translator, an injected authenticated V1 transport and the V2 response translator in one call. Only routes with both a verified request mapping and a verified response mapping complete; the rest are rejected explicitly instead of leaking V1 shapes.
- `GET /api/event` is returned as a `Stream` hand-off so the future HTTP layer owns the long-lived connection.
- Upstream non-2xx answers and loopback `IOException`s become explicit `502` rejections; the V1 error body is never passed to the browser.
- `CodeArtsV1BasicAuth` builds the Basic Auth header server-side. Credentials stay out of the request/response models and belong to the transport implementation.
- `OpenCodeV2SseFrameBuffer` reassembles arbitrary chunks into complete SSE frames, accepts LF and CRLF separators, and fails closed above 256 KiB instead of buffering without bound.

## Still open

- Loopback HTTP server that hosts the adapter and proxies the original UI assets.
- HTTP transport applying the Basic Auth header, with request size limits.
- Socket writer and backpressure for the event stream.
- Browser-side shim that makes the original UI emit V2 requests.
- Device-level verification; the current WebView still talks to the CLI origin directly.
