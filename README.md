# CodeArtsAndroid

CodeArtsAndroid 是华为云码道 CodeArts Agent CLI 的 Android 本地运行壳，当前运行链路为 Android WebView → 手机本地 CodeArts CLI 服务 → PRoot + Ubuntu 24.04 ARM64。

## 当前状态与产品边界

- APK 启动后自动检查并启动 Android/Bionic PRoot + Ubuntu 24.04 ARM64 中的官方 CodeArts CLI。
- WebView 当前打开本地 CLI 服务根页面 `http://127.0.0.1:4096/`。在当前 CLI 版本中，该本地管理页显示为 **OpenCode Desktop v1.19.6**；它是 CLI 内置的本地管理 UI，不是华为云 `/chat/home` 网页端。
- 华为云官方网页端 `https://devcloud.cn-north-4.huaweicloud.com/chat/home` 是云端产品界面；官方文档没有公开支持把该网页端的 Agent 请求切换到手机里的本地 CLI 服务。
- CLI `codearts serve` 提供本地服务管理页面与 API；`codearts attach` 是连接该服务的 TUI 客户端。它们与云端 Web Workbench 不是同一个部署形态。
- 因此，当前 APK 没有再显示云端切换按钮，也没有把 OpenCode 本地页面冒充成华为云官方 Workbench。

## 官方文档证据

- [码道桌面端和网页端概述](https://support.huaweicloud.com/usermanual-codeartsdesktop/desktop_0001.html)：桌面端与网页端是不同部署形态，功能矩阵存在差异。
- [自然语言发起任务](https://support.huaweicloud.com/usermanual-codeartsdesktop/desktop_0007.html)：桌面端创建任务可选择新建工作空间或打开本地文件夹；网页端流程没有该本地文件夹选择步骤。
- [CLI 命令指南](https://support.huaweicloud.com/usermanual-cli/codeartsagent_cli_0034.html)：`codearts serve` 启动无界面本地服务，`--mdns` 可通过 `.local` 域名访问 Web 管理页面与 MCP 接口；`codearts generate` 导出本地服务 OpenAPI 描述与 JS SDK 示例。

## 本地 CLI 接口契约采集

本分支新增了非阻塞的接口契约采集：

1. 启动 `codearts serve` 时，在后台执行有 30 秒超时限制的 `codearts generate`，不阻塞 Web 服务启动。
2. 输出缓存到 `/root/.codeartsdoer/cli-data/codearts-openapi.raw`，并按 `codearts --version` 缓存版本。
3. 只接受含 `paths` 的 OpenAPI 文档；失败时保留旧缓存，不让生成任务影响服务。
4. Android 等待当前 CLI 版本的契约生成完成，移除 `example`、`examples`、`default` 字段，并对 AK、SK、服务器密码作精确脱敏。
5. 脱敏结果导出到 Android 的 `Downloads/CodeArtsAndroid/codearts-local-api-contract.json`，用于后续按真实接口开发本地 CodeArts 前端。

这份 OpenAPI 是本地 CLI API 契约，不是华为云 Workbench 的云端 API 规范，也不代表云端网页端已经支持本地执行。

## 目标架构

下一阶段依据实际生成的 OpenAPI 契约实现 Android 本地 Web 前端，通过本地 CLI API 完成会话、消息、任务执行与文件能力。界面可以参考华为云 CodeArts 网页端的交互与视觉规范，但必须明确它是本项目的本地适配前端，而不是华为云官方网页端源码。

```text
Android WebView（本地 CodeArts 适配前端）
  └── 127.0.0.1 本地 API
        └── codearts serve
              └── PRoot + Ubuntu 24.04 ARM64
                    └── 官方 CodeArts CLI
```

## 安全边界

- 本地服务仅监听 `127.0.0.1:4096`，不启用 mDNS，不暴露到局域网或公网。
- CLI AK/SK 使用 Android Keystore AES-GCM 加密保存，并注入 CLI 子进程。
- 本地服务临时用户名和密码仅用于回环服务认证。
- OpenAPI 导出会删除示例与默认值，并对当前 AK/SK 和服务密码进行精确脱敏；原始契约只保存在应用私有 rootfs 中。
- 工作区信任只授权 guest 路径 `/workspace`，不自动信任根目录或手机共享存储。

## 开发与构建

需要 JDK 17、Android SDK 35、Gradle 8.9。

```bash
bash ./scripts/prepare-proot-loader.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

CI 验证 PRoot 启动脚本、生成的 Bash entrypoint 语法、接口契约安全脱敏单元测试、Android 单元测试、APK 签名与 ARM64 loader。
