# CodeArtsAndroid

CodeArtsAndroid 是华为云码道 CodeArts Agent CLI 的 Android 本地运行壳。应用只有一个工作台入口：**本地 CodeArts CLI 自带的 Web 管理页面**。

## 产品入口

- APK 启动后自动检查并启动 Android/Bionic PRoot + Ubuntu 24.04 ARM64 中的官方 CodeArts CLI。
- 本地服务就绪后，Android WebView 直接打开 `http://127.0.0.1:4096/`，由正在运行的 `codearts serve` 提供页面与 API。
- APK 不再加载华为云云端 `/chat/home`，不再显示底部“官方工作台”切换按钮。
- APK 不再把自制 Dashboard 或 `codearts attach` TUI 当作 Web 工作台。
- WebView 的页面、静态资源、接口与 WebSocket 请求直接交给本机 CodeArts 服务；APK 只提供 Android 容器、文件选择、认证配置、工作区信任和运行时管理。
- 本机服务只监听 `127.0.0.1:4096`，mDNS 关闭，不向局域网广播服务。

## 架构

```text
Android APK
  ├── Android WebView（全屏，无底部云端入口）
  │     └── http://127.0.0.1:4096/
  │           └── CodeArts CLI 自带 Web 管理页面
  │                 ├── 官方本机 API
  │                 ├── 会话 / Agent / 模型 / 工具
  │                 └── /workspace 文件与任务操作
  │
  └── Android 前台服务
        └── Android linker64 + PRoot
              └── Ubuntu 24.04 ARM64
                    └── 官方 CodeArts CLI
                          └── codearts serve --hostname 127.0.0.1 --port 4096
```

## 本地运行环境

- PRoot guest loader 随 APK 安装到 Android `nativeLibraryDir`。
- PRoot 主程序与 Ubuntu rootfs 在首次启动时下载并校验。
- 用户配置的 CodeArts CLI AK/SK 使用 Android Keystore AES-GCM 加密保存，并由 Android 进程注入 CLI 环境；日志会对凭据脱敏。
- 本地服务器的临时用户名和密码仅用于回环服务认证。
- 工作区信任只授权 guest 路径 `/workspace`，不自动信任根目录或手机共享存储。
- 本地服务绑定 `127.0.0.1`，不启用 `--mdns`，不暴露到局域网或公网。

## 官方 Web 管理页面说明

华为云 CLI 文档说明 `codearts serve` 提供本地服务，并说明启用 `--mdns` 后可通过 `codearts.local:4096` 访问 Web 管理页面和 MCP 接口。此 APK 不启用 mDNS，以保持服务仅在手机回环地址可访问；应用直接请求同一服务的 `127.0.0.1:4096/` 根路径。真机上仍需确认当前安装 CLI 版本是否在 loopback 根路径提供完整 Web 管理页面。如果该版本只在 mDNS 模式提供页面，应用会显示真实 HTTP/WebView 错误，不会以自制页面冒充官方 UI。

## 开发与构建

需要 JDK 17、Android SDK 35、Gradle 8.9。

```bash
bash ./scripts/prepare-proot-loader.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

验证包含 PRoot 启动脚本、回环绑定、工作区映射、Kotlin 单元测试、APK 签名、包名和 ARM64 PRoot loader。

## 已知边界

- 本地 Web 管理页面是否能在当前 CLI 版本的 loopback 根路径完整呈现，需要 OnePlus 真机验收。CLI 文档对通过 mDNS 的 Web 页面地址有明确说明，但本 APK 刻意不启用 mDNS 或 LAN 暴露。
- 本地云端服务与手机本机服务仍是不同的执行位置；本 APK 只保留本地 CLI 入口，不再内嵌云端 WorkWeb。
