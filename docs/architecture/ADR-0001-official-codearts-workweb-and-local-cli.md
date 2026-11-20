# ADR-0001: Official CodeArts WorkWeb versus local CodeArts CLI

- Status: Investigation complete; implementation decision pending API compatibility proof
- Date: 2026-11-20
- Branch: `investigate/official-codearts-workweb`

## Context

The product requirement is an Android application that runs the Huawei Cloud CodeArts Agent CLI locally inside Android/Bionic PRoot + Ubuntu ARM64, while presenting the official CodeArts chat experience in Android WebView.

The official reference supplied for that experience is:

`https://devcloud.cn-north-4.huaweicloud.com/chat/home`

This is not the same thing as the local CLI server page exposed by `codearts serve`.

## Direct inspection of the official WorkWeb page

The unauthenticated HTML for `/chat/home` was fetched directly on 2026-11-20. It identifies itself as:

- HTML title: `码道CodeArts`
- base path: `/chat/`
- platform: `devcloud`
- app name: `chat`
- bundled frontend: Huawei CDN path `CodeArtsWorkWeb/126.11.2.20261117152919/hws/assets/`
- primary entry bundle: `index-B1jcQCDE.js`
- primary stylesheet: `index-DxNZo7Yf.css`
- lazy-loaded chat component: `ChatView-Cv7XVkTR.js`
- lazy-loaded layout: `DefaultLayout-uDJ9N1DG.js`

The unauthenticated page renders the official CodeArts shell, including the CodeArts logo, "新建任务", "暂无任务", "登录华为云", "连接到AtomGit", task prompts, and example cards. It also embeds a login iframe at `/chat/login?service=...`.

The page sets `window.app_cookie_prefix = 'cftk'` and includes the Huawei DevCloud cookie marker `devclouddevuibjtcftk`. The lazy-loaded chat bundle contains a cloud service path:

```javascript
const T3 = "/codebaseservice/v1/cloudagent";
```

The same bundle constructs request headers including `x-requested-with`, `x-codearts-doer-scenario-type`, and `cftk`, then calls the configured cloud request client. This is direct evidence that at least part of the official WorkWeb feature flow is backed by Huawei DevCloud's cloud service and authenticated web session, not by the local CLI's loopback endpoint.

The page's full authenticated interaction and complete network map have not been inspected because no authenticated Huawei Cloud browser session was available. Do not infer that the one observed cloud path is the only WorkWeb API.

## Official local CLI contract

Huawei's CLI command guide documents:

- `codearts serve` starts a server **without a GUI**.
- The server listens on `127.0.0.1:4096` by default.
- The user configures `CODEARTS_SERVER_USERNAME` and `CODEARTS_SERVER_PASSWORD` for server access.
- `codearts attach <url>` connects a local CLI to a running CodeArts CLI server using those server credentials.
- `codearts generate` prints the server OpenAPI description and JavaScript SDK examples to stdout.

Official source: https://support.huaweicloud.com/usermanual-cli/codeartsagent_cli_0034.html

The local server used by this Android project is therefore an independent API surface. The previous device log also showed local API routes such as `/pty/shells` and a local `ptyID` schema validation error. That route shape is not evidence that the cloud WorkWeb's `/codebaseservice/v1/cloudagent` service can be replaced by the local CLI server.

## Finding

The official WorkWeb page and the local CLI `serve` endpoint are separate products/interfaces:

| Official WorkWeb | Local CLI server |
|---|---|
| Huawei DevCloud-hosted web app at `/chat/home` | Android-local `http://127.0.0.1:4096` |
| Huawei CDN WorkWeb bundle | CodeArts CLI `agentkernel` runtime |
| Huawei Cloud login and `cftk` web cookie flow | User-defined `CODEARTS_SERVER_USERNAME/PASSWORD` |
| Cloud service path observed: `/codebaseservice/v1/cloudagent` | Local CLI OpenAPI from `codearts generate` |
| Chat/task workspace shell | CLI's documented headless `serve` API |

Simply navigating the APK WebView to the official URL will display the official CodeArts product, but it will use the user's Huawei Cloud web session and cloud WorkWeb services. It does **not** automatically connect to the Ubuntu-hosted local CLI.

Conversely, simply serving the official page's static JavaScript from the APK and changing its hostname to `127.0.0.1:4096` is not a valid integration: the observed authentication mechanism and cloud service route are different from the local CLI's server credentials and generated OpenAPI.

## Decision

Do not silently replace the local app with a cloud-only WebView, and do not claim that the official WorkWeb frontend has been connected to the local CLI.

The intended local-first product needs one of these separately validated paths:

1. **Supported official integration:** Huawei provides a supported configuration/API that allows official WorkWeb to attach to a local `codearts serve` endpoint. No such configuration has been found in the inspected page or CLI command documentation yet.
2. **Compatibility adapter:** implement a translation layer that maps the official WorkWeb requests and authentication contract to the local CLI API. This requires a complete authenticated WorkWeb API map and the local `codearts generate` OpenAPI document; neither is available yet. Do not guess mappings for chat/task/streaming operations.
3. **Local-first CodeArts client:** retain the local CLI server and implement the CodeArts interaction model against the generated local OpenAPI. This may reproduce the official visual/interaction language, but it is an Android-owned frontend, not the official WorkWeb bundle.

The existing generic API explorer in the previous prototype is not the final UI and must not be described as an official CodeArts interface.

## Next verification steps

- Obtain the actual `codearts generate` output from the running Android CLI and save the full OpenAPI document plus CLI version as a build/test artifact.
- Obtain an authenticated official WorkWeb network trace (URL, method, request/response shape, streaming behavior; redact cookies and tokens) from an explicitly authorized Huawei Cloud session.
- Compare the two operation sets and authentication flows. Produce a route-by-route compatibility matrix before implementing any adapter.
- If Huawei's official UI cannot be configured for local CLI, preserve the local-first requirement and build the appropriate native client rather than presenting the cloud page as a local UI.
- Keep the two execution modes explicit if the product later supports both: "官方云端 WorkWeb" and "本地 CodeArts CLI". Never imply the cloud mode runs tasks inside the phone's Ubuntu workspace.
