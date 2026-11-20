# CodeArtsAndroid

CodeArtsAndroid 是华为云 CodeArts Agent CLI 的 Android 本地运行工作台。APK 在 Android/Bionic PRoot + Ubuntu 24.04 ARM64 中运行官方 CLI，并由 APK 自带的移动端 WebView 前端连接本机 CLI API。

## 当前产品架构

- Android WebView 显示 APK 内的 CodeArts 本地工作台，不再加载 OpenCode Desktop 原始页面。
- 工作台的会话、消息、模型、Agent、文件、权限审批和问题交互均调用正在运行的本地 CLI API。
- API 访问地址为 `http://127.0.0.1:4096`；`codearts serve` 仍在 Ubuntu PRoot 中运行。
- WebView 只拦截首页、CSS 和 JavaScript 三种静态资源；`/session`、`/provider`、`/agent`、`/event`、`/file`、`/permission`、`/question`、`/cag/*` 等请求不由 APK 伪造，直接交给本地 CLI。
- 本地工作台的 UI 是 CodeArtsAndroid 项目自带的适配前端，参考 CodeArts 的交互模型；它不是华为云 `/chat/home` 官方网页源码。

## 本地 API 契约判断

用户从当前安装的 CLI 导出的 OpenAPI 文档显示：

- OpenAPI `info.title` 为 `opencode`，`description` 为 `opencode api`，版本为 `1.0.0`。
- 契约包含 272 个路径项、337 个 HTTP 操作。
- 其中包含 OpenCode 兼容的核心端点（会话、消息、提供商、文件、PTY、事件流等）以及华为 CodeArts 的 `/cag/*` 扩展（模型、Agent、技能、代码库、MCP、记忆、任务等）。
- 标准聊天使用 `POST /session/{sessionID}/prompt_async`，实时事件通过 `GET /event` 的 `text/event-stream` 返回。
- CodeArts 模型列表和扩展 Agent 使用 `GET /cag/model`、`GET /cag/agent`；通用提供商和 Agent 信息分别来自 `GET /provider`、`GET /agent`。

因此，原先看到 OpenCode Desktop 是本地 CLI 服务内置前端的产品标识；本项目现在保留 CLI API/执行引擎，换成 APK 自带的 CodeArts 本地工作台界面。

## 当前本地工作台功能

- 新建会话、历史会话切换
- 消息历史、异步发送、SSE 事件刷新、停止当前会话
- Provider 模型和 CodeArts 扩展模型列表
- 通用 Agent 和 CodeArts 自定义 Agent 列表
- `/workspace` 文件列表和文本文件预览
- Agent 权限请求（允许一次、始终允许、拒绝）
- Agent 问题请求（按问题选项或自定义答案提交）

## 安全边界

- 本地 CLI 服务绑定 `127.0.0.1:4096`；mDNS 关闭，不暴露到局域网。
- WebView 只有本地静态 shell 与同源 API，不加载云端 WorkWeb 页面。
- 本地服务器临时用户名和密码由 Android 进程生成，通过现有 WebView HTTP Basic Auth 回调使用；JavaScript 不读取或保存这些凭据。
- CLI AK/SK 使用 Android Keystore AES-GCM 加密保存，并仅注入 CLI 子进程。
- 工作区信任仅授权 guest 路径 `/workspace`。

## 开发与构建

需要 JDK 17、Android SDK 35、Gradle 8.9 和 Node.js（用于工作台脚本语法检查）。

```bash
bash ./scripts/prepare-proot-loader.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

CI 验证 PRoot 启动、运行时资源完整性、WebView 静态路由、JavaScript 语法、API 透传约定、Kotlin 单元测试、APK 签名与 ARM64 loader。
