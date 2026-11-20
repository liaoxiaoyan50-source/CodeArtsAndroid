# CodeArtsAndroid

CodeArtsAndroid 是 Android 端的华为云码道容器应用。它提供两个明确分离的入口：

1. **官方云端 WorkWeb（默认首页）**：Android WebView 直接打开华为云官方页面  
   `https://devcloud.cn-north-4.huaweicloud.com/chat/home`
2. **本地 CodeArts CLI（按需启动）**：Android/Bionic PRoot + Ubuntu 24.04 ARM64 中安装并运行官方 CodeArts CLI。

这两个入口不能混为一谈。官方 WorkWeb 使用华为云网页登录态和云端服务；本地 `codearts serve` 是独立的无界面 API 服务。当前没有证据证明官方 WorkWeb 能把任务转发到手机里的 Ubuntu CLI。

## 产品入口

- APK 启动后直接加载官方 WorkWeb，不先要求安装 PRoot、配置 CLI AK/SK 或启动本地服务。
- WebView 保留 JavaScript、DOM Storage、文件选择和 Huawei Cloud 登录所需的 Cookie 支持。
- 华为云及华为官方 HTTPS 域名内的登录导航留在 WebView；其他 HTTPS 外链交给系统浏览器。
- 页面右下角的 **本地 CLI** 入口用于按需进入本地运行环境。
- 本地模式会显示 PRoot / Ubuntu / CLI 初始化状态和日志；本地 CLI 服务成功启动后不会再把自制 API Dashboard 冒充官方 WorkWeb。

## 架构

```text
Android APK
  ├── 默认：Android WebView
  │     └── Huawei Cloud CodeArts WorkWeb (/chat/home)
  │           └── Huawei Cloud web login + cftk session
  │
  └── 可选：本地 CodeArts CLI
        └── Android linker64
              └── Android/Bionic PRoot
                    └── Ubuntu 24.04 ARM64
                          ├── 官方 CodeArts CLI
                          ├── codearts generate
                          └── codearts serve --hostname 127.0.0.1 --port 4096
```

## 云端与本地的边界

| 能力 | 官方 WorkWeb | 本地 CLI |
|---|---|---|
| 页面 | 华为云官方 Web 页面 | 本地运行状态与日志 |
| 身份认证 | Huawei Cloud Web 登录态 / Cookie | CLI AK/SK 与本地 CLI 服务认证 |
| 执行位置 | 华为云云端服务 | 手机 Ubuntu / PRoot |
| API | WorkWeb 云端 API | `codearts generate` 导出的本地 OpenAPI |
| 自动互通 | **未证实，不作此承诺** | 独立运行 |

官方 CLI 文档将 `codearts serve` 定义为无界面服务，并提供 `codearts attach` 作为 CLI 客户端连接方式；`codearts generate` 导出的是本地服务 OpenAPI。不得将本地服务直接替换成 WorkWeb 的云端 API，也不得声称官方 WorkWeb 任务已经在手机本地执行。

## 本地运行环境

- PRoot guest loader 随 APK 安装到 Android `nativeLibraryDir`。
- PRoot 主程序与 Ubuntu rootfs 在用户首次进入“本地 CLI”模式时下载并校验。
- 用户需在本地 CLI 模式配置华为云 CLI AK/SK；凭据使用 Android Keystore AES-GCM 加密保存，服务日志对密钥脱敏。
- 工作区信任仅授权 guest 路径 `/workspace`，不自动信任根目录或手机共享存储。
- 本地 `codearts serve` 仅绑定 `127.0.0.1`，不暴露到局域网或公网。

## 开发验证

需要 JDK 17、Android SDK 35、Gradle 8.9、Node.js。

```bash
bash ./scripts/prepare-proot-loader.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

验证包括 Android 运行脚本、前端语法、OpenCode 品牌残留检查、Kotlin 单元测试、APK 签名、包名与 ARM64 PRoot loader。

## 当前限制

- 官方 WorkWeb 的云端 UI 已作为默认 WebView 页面，但真机上的 Huawei Cloud 登录、文件上传、会话交互仍需在设备上验收。
- 官方 WorkWeb 与本地 CLI 的请求协议、认证和执行通道尚未打通。要实现云端 UI 操作手机本地 CLI，需要华为官方支持的本地连接配置，或一份经过授权且脱敏的完整 WorkWeb 网络追踪，以及实际 CLI OpenAPI 后再逐接口验证。
- 旧版 APK 内自制 API Explorer 仍是原型资源，不再作为默认首页，也不代表官方工作台。
