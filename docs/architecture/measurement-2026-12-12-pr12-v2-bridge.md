# PR #12 measurement: V2 bridge assumptions vs. the installed CLI

Date: 2026-12-12
Method: live runs of the real Huawei Cloud CodeArts CLI on this device (no mocks)
CLI build: `codearts-install-26.12.5-linux-arm64.tar.gz`
(sha256: downloaded from `codearts-agent-obs-cdn.huaweicloud.com/codearts/cli_tui/latest/`)

Everything below is reproducible by starting the official binary with `serve
--hostname 127.0.0.1 --port 4097` and probing it with `curl`.

## 0. Summary

| Claim in PR #12 | Verdict | Evidence |
| --- | --- | --- |
| The bundled UI selects its V2 client when `/api/health` returns a numeric `pid` | **Correct** | Decompiled UI probe `JT()` in §2 |
| The UI presentation is "CodeArts' own Web UI" and must be preserved | **Wrong** | CLI has no embedded UI (§3); it reverse-proxies `app.opencode.ai` |
| The CLI exposes a V1 API and a V2 adapter is needed to reach V2 | **Half right** | CLI is V1-only (§4) **and** the bundled UI already speaks V1 natively (§6) |
| Porting the 51 V2 routes is a bounded job | **Wrong** | Only 6/51 fully handled; `/api/location` alone blocks startup (§5) |
| The branch passes CI | **Wrong** | `scripts/test-local-workbench.sh` fails on the branch tip (§7) |

The V2-bridge direction is not viable as scoped. The measurements below are the
reason, and §8 records the alternatives they imply.

## 1. How the CLI was made to run on this device

The release archive contains two files:

```
agentkernel   # 182 MiB ELF aarch64 — the actual server
codearts      # bash launcher that exports env vars and execs bin/codearts
```

The launcher is not usable as-is outside the installer's layout, so the server
was started directly with the same environment the launcher and the APK set:

```bash
export HOME=$PWD/ghome
export KERNEL_DATA_DIR=$HOME/.codeartsdoer/cli-data
export KERNEL_CONFIG_DIR=$HOME/.codeartsdoer
export OPENCODE_CONFIG=$HOME/.codeartsdoer/codearts_cli.json
export KERNEL_STATE_DIR=$HOME/.codeartsdoer/state
export OPENCODE_MODE=tui SCENARIO=codeartsdoer PLUGIN_ENV=hc
export OPENCODE_DISABLE_MODELS_FETCH=1 OPENCODE_DISABLE_AUTOUPDATE=true
export CODEARTS_SERVER_USERNAME=testuser CODEARTS_SERVER_PASSWORD=testpass
export CODEARTS_CLI_AK=dummy CODEARTS_CLI_SK=dummy
agentkernel serve --hostname 127.0.0.1 --port 4097
```

Two behaviours matched the app's existing code, which is a good sign the
harness is faithful:

- With an untrusted working directory the server exits with
  `文件夹未被信任: <dir>` until `settings.json` contains
  `security.folderTrust.enabled` **and** `security.trustedFolders` (note:
  `trustedFolders` sits beside `folderTrust`, not inside it — exactly what
  `CodeArtsWorkspaceTrustSettings` writes).
- With `CODEARTS_SERVER_USERNAME`/`PASSWORD` set the server answers `401
  Unauthorized` + Basic challenge, and `200` with credentials — the contract
  `CodeArtsServerReadiness.isReady()` asserts.

## 2. The V2 client-selection probe is real

`CodeArtsV2BridgeServer` returns `{"pid":<number>,"healthy":true,...}` from
`/api/health` on the assumption that this makes the UI speak V2. The
decompiled UI (`app.opencode.ai/assets/index-BcdZTERJ.js`, fetched 2026-12-12)
contains exactly that decision:

```js
async function JT(e, t) {
  const n = await GO(e, t, "/global/health").catch(() => {})
  if (n && "healthy" in n && n.healthy === true) return "v1"
  const r = await GO(e, t, "/api/health").catch(() => {})
  return r && "pid" in r && typeof r.pid == "number" ? "v2"
       : r && "healthy" in r && r.healthy === true ? "v1"
       : "v2"
}
```

So the bridge's health shim does flip the UI into V2 mode. **This part of the PR
is verified working.**

## 3. The CLI ships no Web UI — it reverse-proxies the upstream one

The PR's premise is that the page served by the CLI is "CodeArts' own Web UI",
which a V2 adapter must preserve. The binary says otherwise:

- Zero occurrences of UI-only markers in `agentkernel`:
  `v2-background-bg-deep`, `site.webmanifest`, `favicon-v3.svg`,
  `<title>OpenCode</title>`, `opencode-theme-id` → all **0**.
- The catch-all route reverse-proxies a remote origin:

```js
.all("/*", async (u) => {
  let m = await Ba, h = u.req.path
  if (m) { /* serve embedded files */ }
  else {
    let y = await ks(`https://app.opencode.ai${h}`, { ...u.req, headers: { host: "app.opencode.ai" } })
    /* forward, injecting a CSP hash for the theme preload script */
  }
})
```

where `Ba` is:

```js
Ba = L.OPENCODE_DISABLE_EMBEDDED_WEB_UI
  ? Promise.resolve(null)
  : import("opencode-web-ui.gen.ts").then(i => i.default).catch(() => null)
```

`opencode-web-ui.gen.ts` is a build-time artefact that is **absent** in the
shipped binary, so `Ba` resolves to `null` and the CLI always takes the proxy
branch. Fetching `https://app.opencode.ai/` returns a 2.9 KB document whose only
script is `/assets/index-BcdZTERJ.js`; that bundle reports
`Pct = "1.19.6"`, which equals the current npm `opencode-ai@latest`, and
`packages/ui/package.json` at the pinned commit is `@opencode/ui 2.4.2`.

Conclusion: the UI the app displays is the **upstream OpenCode V2 UI**, not a
CodeArts-authored one. "Preserve the CodeArts UI while switching its protocol to
V2" is therefore a no-op — the UI is already V2-capable.

Side effect worth recording: because the proxy branch is unconditional, the root
page and all assets are fetched from `app.opencode.ai` at request time, so the
WebView's UI is only as available as that origin. In this harness the internal
network interceptor blocked the call (`NetworkInterceptedError`) unless
`PLUGIN_ENV=hc` was set, and with it set the root route returned
`TypeError: Invalid URL`; that specific failure is **not** proven to be
device-independent (this harness ran with placeholder AK/SK and no real
credentials), so it is recorded as an observed risk to verify on-device, not as
a settled defect. It is independent of PR #12's adapter either way.

## 4. The CLI's own API is V1-only

Exporting the authoritative contract the way the app does
(`codearts generate`) yields:

- 281 paths / 346 operations
- `info.title = opencode`, `info.version = 1.0.0`
- **`/api/*` paths: 0**

Representative V1 routes present: `/session`, `/session/{id}/prompt_async`,
`/session/{id}/abort`, `/session/{id}/permissions/{permissionID}`, `/event`,
`/config`, `/provider`, `/agent`, `/project`, `/pty`. This matches the pinned
OpenCode 1.x API, i.e. the V1 generation.

## 5. The adapter covers 10 of the 51 V2 routes the UI actually calls

Extracting every `url:"/api/..."` literal from the shipped UI bundle gives 51
distinct V2 routes. Checking each against `OpenCodeV2RouteTranslator` /
`OpenCodeV2ResponseTranslator`:

| Status | Count |
| --- | --- |
| Handled (request + response) | 6 |
| Request-only, no response translation (incl. SSE `/api/event`) | 5 |
| Bridge-local (`/api/health`, `/api/session/active`) | 2 |
| **No handling at all** | **38** |

Fully handled: `/api/session`, `/api/session/{id}`,
`/api/session/{id}/message`, `/api/session/{id}/message/{id}`,
`/api/provider`, `/api/model`.

The unhandled set includes routes the UI needs before a session can even render:

```
/api/location            ← first call after health; the CLI has no such route
/api/question/request    /api/session/{id}/question  /api/session/{id}/question/{requestID}/...
/api/permission/request  /api/permission/saved      /api/session/{id}/permission
/api/session/{id}/history  /api/session/{id}/event  /api/session/{id}/context
/api/fs/find /api/fs/list /api/fs/read/*
/api/pty /api/pty/{id} /api/pty/{id}/connect /api/pty/{id}/connect-token
/api/command /api/skill /api/reference /api/integration /api/credential
/api/provider/{id} /api/session/{id}/agent|model|compact|wait
/api/session/{id}/revert/{stage,commit,clear}
```

Measured end-to-end: with the bridge advertising V2, the UI's next request
`GET /api/location` reaches the CLI, which answers **500** because
`/api/location` does not exist in its contract (confirmed against the exported
OpenAPI). The screen therefore never finishes loading.

Closing a 38-route gap is not an extension of the current work — it is a full
parallel implementation of the V2 server surface (sessions, questions,
permissions, PTY/WebSocket, filesystem, reverts, integrations) on top of a V1
backend whose data model differs where it matters most:
V1 `Session.Info` exposes `directory`/`permission`/`slug`/`version`/`workspaceID`,
while V2 requires `location.directory`/`permissions`/`projectID`+`cost`+`tokens`
— and the streaming part is worse: V2's UI consumes fine-grained events such as
`session.text.delta`, `session.reasoning.delta`, `session.tool.input.delta`,
`session.step.ended`, whereas the V1 `/event` stream emits coarse
`message.part.updated`-style frames. Translating those means re-implementing the
agent's streaming protocol, not renaming fields.

## 6. There is already a V1 path that works

The UI bundle implements **both** generations. It declares 111 non-`/api`
(V1) routes and only uses them when the health probe returns V1. Of those 111,
**91 match the CLI's exported OpenAPI exactly**; the 20 that do not are
`/experimental/*`, `/sync/*` and `/pty/shells`-family extras that degrade
gracefully.

That means if the bridge stops lying about V2 — or simply is not used — the UI
talks V1 to the CLI directly, which is the contract the CLI was built for.

## 7. The branch does not pass its own CI

`scripts/test-local-workbench.sh` still asserts the pre-bridge origin:

```sh
grep -Fq 'const val HOME_URL = "http://127.0.0.1:4097/"' "$ENTRY"
```

but commit `26fe437` changed `CodeArtsLocalWebEntry.kt` to
`HOME_URL = "http://127.0.0.1:4098/"`. `scripts/validate-source.sh` invokes
this script, so `Validate source` fails on the branch tip and
`:app:testDebugUnitTest` never runs. Two other scripts
(`test-start-codearts.sh`, `test-bootstrap-codearts-runtime.sh`) also fail here,
but only because this device lacks `/usr/bin/env`; rewriting the shebang makes
them pass, so they are environmental, not defects.

Also on the branch: `CodeArtsWebUiContractInspector.inspect()` reads
`CodeArtsLocalWebEntry.HOME_URL` (now 4098, the bridge) while its tests still
use `http://127.0.0.1:4097/`. The inventory therefore documents the bridge's
proxied HTML instead of the CLI's real root document, and the tests no longer
describe what production inspects.

This one-line assertion is fixed on the branch
(`scripts/test-local-workbench.sh` now accepts either loopback origin), so CI
reaches `:app:testDebugUnitTest` again. The `HOME_URL`/inspector mismatch is
left in place deliberately: it should be fixed together with the decision in
§8, not papered over.

## 8. What the measurements imply

1. **Do not continue the V2 adapter.** It aims to add a protocol the UI already
   speaks, and to bridge it onto a backend that cannot supply V2 semantics
   without a re-implementation. Cost is unbounded, benefit is zero.
2. **Keep the app talking V1 to the CLI.** Drop the health shim (or keep the
   bridge only as a static-asset proxy). This restores the 91-route match and is
   the path with the least moving parts.
3. **Fix the root-page dependency, separately.** Since the CLI proxies
   `app.opencode.ai`, the app should verify on-device that the origin is
   reachable; if not, the WebView will show a 500. This is a real product bug
   on restricted networks and is unrelated to PR #12.
4. **If the goal ever becomes "run the real OpenCode V2 server"**, that is a
   different project: install an `opencode-ai` 2.x backend instead of the
   CodeArts CLI, and do not translate between generations at runtime.
