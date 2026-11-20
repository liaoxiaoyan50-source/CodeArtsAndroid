# CodeArtsAndroid

CodeArtsAndroid 是华为云码道 CodeArts Agent CLI 的 Android 本地运行壳，提供两个明确区分的入口：

1. **官方云端 WorkWeb（默认首页）**：Android WebView 直接加载华为云官方页面  
   `https://devcloud.cn-north-4.huaweicloud.com/chat/home`
2. **本地 CodeArts TUI（按需进入）**：Android/Bionic PRoot + Ubuntu 24.04 ARM64 中运行官方 CodeArts CLI，通过官方 `codearts attach` 连接本机 `codearts serve`，在 APK 内的 xterm.js PTY 终端中承载官方 TUI。

云端 WorkWeb 与手机本地 CLI 是两套独立执行环境。APK 不会把云端 WorkWeb 的任务伪称为在手机 Ubuntu 中运行。

## 产品入口

- APK 启动后直接打开官方 WorkWeb，不先要求安装本地运行环境或填写 CLI AK/SK。
- 页面底部的 **本地 CLI** 入口按需准备 PRoot / Ubuntu / CodeArts CLI。
- 本地服务启动后，APK 启动独立的 PTY 客户端，执行官方 `codearts attach http://127.0.0.1:4096 --dir /workspace`。
- TUI 的消息输入、会话、模型、Agent、MCP 和斜杠命令均由官方 CLI 提供；APK 只承载终端显示与键盘输入。
- 本地 TUI 可通过官方命令（例如 `/help`、`/sessions`、`/models`、`/agents`、`/mcps`）交互。
- WebView 中的 JavaScript bridge 仅在 APK 自己的本地终端页面加载期间注册；切换到华为云官方 WorkWeb 前会移除。
- 官方 WorkWeb 使用 Huawei Cloud Web 登录态；本地 CLI 使用 APK 安全生成的 loopback 服务账号/密码与 CLI AK/SK。

## 架构

```text
Android APK
  ├── 默认：Android WebView
  │     └── Huawei Cloud CodeArts WorkWeb (/chat/home)
  │
  └── 可选：本地 CodeArts TUI
        ├── Android WebView + xterm.js
        │     └── JavaScript 输入/输出桥（仅本地终端页启用）
        │
        ├── Android 前台服务
        │     └── Android linker64 + PRoot
        │           └── Ubuntu 24.04 ARM64
        │                 └── 官方 CodeArts CLI
        │                       └── codearts serve --hostname 127.0.0.1 --port 4096
        │
        └── 独立 PRoot PTY 客户端
              └── util-linux script(1)
                    └── codearts attach http://127.0.0.1:4096 --dir /workspace
```

## 云端与本地的边界

| 能力 | 官方 WorkWeb | 本地 CodeArts TUI |
|---|---|---|
| 界面 | 华为云官方网页 | 官方 CLI TUI，运行在本地 PTY |
| 身份认证 | Huawei Cloud Web 登录态 / Cookie | 本地 CLI 服务临时凭据 + CLI AK/SK |
| 执行位置 | 华为云云端服务 | 手机 Ubuntu / PRoot |
| 工作目录 | 云端 WorkWeb 绑定的工作区 | 手机应用映射目录 `/workspace` |
| 会话/模型/Agent | 云端 WorkWeb | 本地 CodeArts CLI 服务实例 |
| 自动互通 | **未证实，不作此承诺** | **独立本地会话** |

华为云 CLI 文档将 `codearts serve` 定义为无界面服务，并明确提供 `codearts attach <url>` 连接该服务；`attach` 支持服务密码、继续上次会话和指定 Session。APK 正是通过官方 attach 客户端连接本机 serve，而不是把云端 WorkWeb 请求改写成本地 API。

## 本地运行环境

- PRoot guest loader 随 APK 安装到 Android `nativeLibraryDir`。
- PRoot 主程序与 Ubuntu rootfs 在首次进入“本地 CLI”模式时下载并校验。
- Ubuntu CLI bootstrap 安装 `util-linux`，提供 `script(1)` 为官方 TUI 分配 pseudo-terminal。
- xterm.js 5.5.0 在 CI 构建时打包进 APK；本地终端页面不依赖运行时 CDN。
- 用户需在本地 CLI 模式配置华为云 CLI AK/SK；凭据使用 Android Keystore AES-GCM 加密保存，服务日志会对密钥脱敏。
- 工作区信任仅授权 guest 路径 `/workspace`，不自动信任根目录或手机共享存储。
- `codearts serve` 仅绑定 `127.0.0.1`，不暴露到局域网或公网。不要启用 mDNS 或公网访问。

## 开发与构建

需要 JDK 17、Android SDK 35、Gradle 8.9、Node.js 20。

```bash
bash ./scripts/prepare-proot-loader.sh
bash ./scripts/prepare-terminal-assets.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

验证包含 PRoot 启动脚本、PTY attach 脚本、前端语法、xterm 资源、Kotlin 单元测试、APK 签名、包名和 ARM64 PRoot loader。

## 已知边界

- 官方 WorkWeb 登录、文件上传和云端会话仍需真机验收。
- 本地 TUI 是官方 `codearts attach` 客户端；APK 负责提供 Android 终端显示与触控键盘输入。真机 PTY 尺寸、输入法组合键、横竖屏体验仍需设备验收。
- 本地 TUI 与官方云端 WorkWeb 之间没有自动任务转发。云端与本地模式在 UI 中明确分开。
