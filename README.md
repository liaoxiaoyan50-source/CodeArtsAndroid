# CodeArtsAndroid

CodeArtsAndroid 是一个 Android ARM64 本地运行壳：**Android/Bionic PRoot + Ubuntu 24.04 ARM64 + 华为云官方 CodeArts Agent CLI + Android 自带的 CodeArts 本地工作台**。

目标不是把 OpenCode Android 客户端打包进 APK，也不再把 CodeArts CLI 内嵌的 OpenCode 派生网页作为产品界面。Android WebView 加载 APK 自己的 CodeArts 工作台；后台仍运行官方 CodeArts CLI 和它的本地服务。

## 架构

```text
Android APK
  ├── CodeArts 本地工作台（WebView 资源随 APK 打包）
  │     ├── 工作台概览
  │     ├── 当前 CLI 版本的 API 能力目录
  │     └── API 调用器（写入类操作二次确认）
  │
  └── Android 前台服务
        └── Android linker64
              └── Android ARM64 PRoot
                    └── Ubuntu 24.04 ARM64
                          ├── 官方 CodeArts CLI
                          ├── codearts generate
                          └── codearts serve --hostname 127.0.0.1 --port 4096
```

官方文档将 `codearts serve` 定义为无界面服务器，并提供 `codearts attach` 作为客户端连接方式；同时提供 `codearts generate` 导出当前服务端 OpenAPI 描述和 JavaScript SDK 示例。因此 APK 不再把 `serve` 返回的 OpenCode 派生网页当作产品界面，而是依据当前 CLI 的实际 OpenAPI 描述构建本地工作台。

## 当前实现

- Android Kotlin WebView 壳，首页、CSS、JavaScript 和应用标识来自 APK 内的 `app/src/main/assets/codearts/`，不加载 CLI 自带的 OpenCode 页面。
- WebView 仍使用 `http://127.0.0.1:4096/` 同源入口。Android 只拦截工作台静态资源和 OpenAPI 描述地址；`/session`、`/provider`、`/pty` 等实际 API 请求继续交给官方 CodeArts 服务。
- 服务启动前运行官方 `codearts generate`，将当前版本的接口描述保存到 `/root/.codeartsdoer/cli-data/codearts-openapi.raw`。工作台自动解析操作、路径、标签和读写类型。
- API 调用器根据 OpenAPI 路径和请求结构显示参数；读取类请求可以直接执行，POST/PUT/PATCH/DELETE 等写入类请求需要二次确认。
- 保留 PRoot guest loader、Ubuntu rootfs、官方 CLI 安装、AK/SK 加密保存、工作区信任和稳定 APK 签名流程。
- 不启用 mDNS，不把服务绑定到局域网或公网。

## 当前阶段边界

这次是前端迁移的第一阶段：移除了 OpenCode 品牌页面作为 APK 的入口，建立了 CodeArts 品牌的本地工作台，并接入当前 CLI 版本的 OpenAPI 自动发现和 API 调用器。

**原生聊天撰写区、多会话工作区、Agent/MCP 专用交互页面尚未完成。** 这些页面需要根据本机实际 `codearts generate` 输出的 schema 实现，不能再凭猜测复刻接口。当前 API 能力目录可以检查和调用该 CLI 实际发布的接口；后续将把验证过的核心接口整理成正式的 CodeArts 页面。

## 首次启动

Ubuntu rootfs 和 CodeArts CLI 不嵌入 APK。PRoot guest loader 随 APK 安装到 Android `nativeLibraryDir`，PRoot 主程序与 Ubuntu rootfs 首次启动时下载。首次运行需要网络和额外存储空间。安装期间请保持应用在前台；网络中断后重新检测会跳过已完成并校验的组件。

用户仍需在应用中配置自己的华为云 AK/SK。凭据使用 Android Keystore AES-GCM 加密保存，服务日志会对密钥脱敏。认证页面：

https://codearts.huaweicloud.com/portal/settings/cli-auth

工作区信任仅授权应用映射的 guest 路径 `/workspace`，不会把根目录或手机共享存储加入可信列表。

## 构建与验证

需要 JDK 17、Android SDK 35、Gradle 8.9、Node.js（用于前端语法检查）。

```bash
bash ./scripts/prepare-proot-loader.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

源码验证包含：

- Android PRoot 启动脚本和 CodeArts OpenAPI 导出顺序检查；
- 前端 JavaScript 语法检查；
- APK 内工作台资源不得出现 OpenCode 品牌字符串；
- Kotlin 单元测试覆盖路由隔离、OpenAPI 文档提取和接口摘要。

GitHub Actions 会额外检查稳定签名证书指纹、APK 包名和 ARM64 PRoot guest loader。后续稳定版可在不卸载、不清除数据的情况下覆盖升级。

## 本地安全

CodeArts 服务只绑定 `127.0.0.1`。官方文档明确提醒 `serve` 是本地开发服务，不应暴露到公网。PRoot 的 fake-root 不是 Android 内核安全边界。


## Official CodeArts WorkWeb compatibility status

The reference URL `https://devcloud.cn-north-4.huaweicloud.com/chat/home` is the Huawei DevCloud-hosted CodeArts WorkWeb frontend (`CodeArtsWorkWeb/126.11.2.20261117152919` in the unauthenticated HTML inspected on 2026-11-20). It uses the Huawei Cloud `/chat/login` flow, the `cftk` web-session cookie, and its chat bundle includes a request to `/codebaseservice/v1/cloudagent`.

This hosted WorkWeb is not currently proven to be a frontend for the local `codearts serve` endpoint. Huawei's CLI documentation defines `serve` as a headless local server and documents `attach` as a CLI client connection, while `codearts generate` exports that server's separate OpenAPI document.

Do not change the default local-first APK to a cloud-only WebView and claim that it runs the local Ubuntu workspace. Before implementing an adapter, obtain both (a) a redacted authenticated WorkWeb network trace and (b) the actual local `codearts generate` OpenAPI output, then build an operation-by-operation compatibility matrix. The detailed investigation is in [ADR-0001](docs/architecture/ADR-0001-official-codearts-workweb-and-local-cli.md).

The generic native workbench currently in the prototype is **not** the official Huawei WorkWeb and is not the final user experience.
