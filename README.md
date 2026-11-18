# CodeArtsAndroid

独立 Android 容器工程：**PRoot + Ubuntu 24.04 ARM64 + 华为云官方 CodeArts CLI serve + Android WebView**。

主界面不是终端。App 在后台启动本机 `codearts serve`，WebView 加载 `http://127.0.0.1:4096/`。

## 当前迭代状态

- Kotlin Android WebView 工程骨架
- 前台服务生命周期管理
- 本地服务端口就绪检测
- WebView 本机地址限制、文件选择器
- 本地服务认证凭据管理
- CLI 启动及首次安装脚本\n- PRoot 与 Ubuntu 24.04 ARM64 自动下载、校验、解压

**重要：当前源码尚未集成 PRoot 二进制和 Ubuntu 24.04 ARM64 rootfs，因此此阶段 APK 不是可直接使用的完整 CodeArts 客户端。**

## 构建

使用 Android Studio 打开工程，安装 JDK 17 和 Android SDK 35。

```bash
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

## GitHub Actions

推送到 main、创建 PR 或手动运行 Android APK Build workflow，都会执行验证、单元测试和 Debug APK 构建。成功后在仓库 Releases 下载 APK。Actions artifact 存储配额可能不足，因此本项目将 APK 发布为私有仓库的 prerelease 资产。

## 本地服务

```bash
codearts serve --hostname 127.0.0.1 --port 4096
```

服务仅绑定 loopback。请勿向局域网或公网暴露。


## Download a cloud-built APK

Open the repository's **Releases** page and download `app-debug.apk` from the newest `CodeArtsAndroid Debug APK` prerelease. Pull-request builds compile but do not publish a release. Release publication requires `contents: write` for the repository's GitHub Actions token.
