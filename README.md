# CodeArtsAndroid

CodeArtsAndroid 是华为云 CodeArts Agent CLI 的 Android 本地运行壳。APK 在 Android/Bionic PRoot + Ubuntu 24.04 ARM64 中运行官方 CLI，并由 Android WebView 直接打开 CLI 自身提供的 Web 管理页面。

## 当前运行架构

- Android WebView 直接加载官方 CLI 服务根页面：`http://127.0.0.1:4097/`。
- Ubuntu PRoot 中运行官方 `codearts serve --hostname 127.0.0.1 --port 4097`。
- **4097 是 CodeArts 专用端口**，不占用手机上 OpenCode 使用的 4096。
- 首页、CSS、JavaScript、会话页面及 API 均由当前安装的 CodeArts CLI 服务提供；APK 不再打包或拦截自制工作台 HTML/CSS/JavaScript。
- APK 仅保留针对本机 `/pty/shells` 的窄范围兼容响应，其余 Web 页面和 API 请求交由官方 CLI 服务处理。
- 服务仅绑定 `127.0.0.1`，mDNS 关闭，不对局域网开放。

## 本地 API 契约

用户从当前安装的 CLI 导出的 OpenAPI 文档显示：

- OpenAPI `info.title` 为 `opencode`，`description` 为 `opencode api`，版本为 `1.0.0`。
- 契约包含 272 个路径项、337 个 HTTP 操作。
- 包含兼容 API（会话、消息、提供商、文件、PTY、事件流等）及华为 CodeArts 的 `/cag/*` 扩展端点。
- 标准聊天使用 `POST /session/{sessionID}/prompt_async`，事件通过 `GET /event` 的 `text/event-stream` 返回。
- CodeArts 扩展模型和 Agent 分别包括 `GET /cag/model` 与 `GET /cag/agent`。

以上是 API 契约元数据，不代表 APK 应自行实现一套替代 Web 前端。应用入口以已安装的官方 CLI `serve` 实际提供的 Web 页面为准。

## 安全边界

- 本地 CLI 服务只绑定 `127.0.0.1:4097`；mDNS 关闭，不暴露到局域网。
- WebView 只允许本机 CodeArts 服务留在应用内；外部 HTTPS 链接交由系统浏览器打开。
- 本地服务使用 Android 进程生成的临时用户名和密码，通过 WebView HTTP Basic Auth 回调使用。
- CLI AK/SK 使用 Android Keystore AES-GCM 加密保存，并仅注入 CLI 子进程。
- 工作区信任仅授权 guest 路径 `/workspace`。

## 开发与构建

需要 JDK 17、Android SDK 35、Gradle 8.9 和 Node.js。

```bash
bash ./scripts/prepare-proot-loader.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

CI 会验证 PRoot 启动、运行时资源、官方 CLI 启动参数、WebView 本地源限制、Kotlin 单元测试、APK 签名与 ARM64 loader。
