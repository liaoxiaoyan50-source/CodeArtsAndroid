# CodeArtsAndroid

独立 Android APK：**Android/Bionic ARM64 PRoot + Ubuntu 24.04 ARM64 + 华为云官方 CodeArts CLI serve + Android WebView**。

主界面不是终端。App 在本地启动官方 `codearts serve`，然后由 Android WebView 加载官方管理页面：

```text
http://127.0.0.1:4096/
```

## 当前实现

- Android Kotlin WebView 壳，WebView 仅允许访问本机 loopback 服务；外部 HTTPS 链接交给系统浏览器。
- 构建时把 PRoot guest loader 作为 APK native library 打包到 `nativeLibraryDir`，以兼容 Android 10+ 对应用可写目录 ELF 执行的 W^X/SELinux 限制；首次启动按需下载并校验 Android/Bionic ARM64 PRoot 主程序和 Canonical Ubuntu 24.04 ARM64 rootfs。
- 自动把官方 CodeArts CLI bootstrap 脚本放入 Ubuntu，并通过 PRoot 执行华为云官方安装脚本。
- 自动检查 CLI 可执行文件，初始化成功后启动 `codearts serve --hostname 127.0.0.1 --port 4096`。
- 前台服务维持本机 Web 服务；为每次服务会话生成临时认证凭据，并在日志中脱敏。
- 根据 Android 当前网络更新 Ubuntu 的 DNS 配置。

## 首次启动要求

Ubuntu rootfs 和 CodeArts CLI 不嵌入 APK。PRoot guest loader 随 APK 安装到 Android `nativeLibraryDir`，PRoot 主程序与 Ubuntu rootfs 首次启动时下载。首次运行需要可用网络，并下载运行时与官方 CLI 安装文件；Ubuntu rootfs 解压也需要额外存储空间。安装期间请保持应用在前台。若网络中断或安装失败，再次点击“重新检测并启动”会跳过已校验完成的组件，继续缺失部分。

官方 CLI 安装和运行要求以华为云文档为准；本工程使用 Ubuntu 24.04 ARM64。用户仍需完成自己的华为云账号授权。

## 构建

使用 Android Studio 打开工程，安装 JDK 17 和 Android SDK 35。

```bash
bash ./scripts/prepare-proot-loader.sh
./scripts/validate-source.sh
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

## GitHub Actions

推送到 main、创建 PR 或手动运行 Android APK Build workflow，都会执行源码验证、单元测试和 Debug APK 构建。main 分支构建成功后，会将 APK 发布为私有仓库 prerelease 资产。

最新 APK：仓库 **Releases** 页面中的最新 `CodeArtsAndroid Debug APK` prerelease。

## 本地服务安全

服务只绑定 `127.0.0.1`，不启用 mDNS，也不绑定局域网或公网。请勿把本地服务地址通过反向代理或端口转发暴露到公网。PRoot 的 fake-root 不是 Android 内核安全边界。


## CodeArts CLI authentication

The app provides an in-app AK/SK configuration dialog. Obtain the credentials from the official CodeArts CLI authentication page:
https://codearts.huaweicloud.com/portal/settings/cli-auth

AK/SK are stored encrypted using Android Keystore AES-GCM. The service passes them as `CODEARTS_CLI_AK` and `CODEARTS_CLI_SK` environment variables to the CLI process and redacts them from captured logs. Never share AK/SK in chat or issue reports.


## CodeArts workspace trust

Huawei Cloud documents the CLI restricted-use flag at `/root/.codeartsdoer/cli-data/settings.json` as `enabled` (default `false`). When it is `true`, the CLI refuses to use an untrusted folder. The app detects this state and asks for explicit confirmation before changing it to `false`.

**Security note:** the documented `enabled=false` option disables restricted-use mode for the CodeArts CLI root user in this PRoot Ubuntu environment; it is not a per-folder allow-list. The app does not change the separate `storage/permission/global.json` command approval policy. PRoot mounts the app workspace at `/workspace` plus the runtime-required `/dev`, `/proc` and `/sys`; it does not directly mount shared phone storage. PRoot is not an Android security boundary. Only confirm trust for projects and files whose source you trust.


For headless startup, an absent CodeArts CLI `settings.json` is treated as unconfigured, not as trusted. The app asks for explicit user consent, then creates the file with `enabled: false` and verifies the persisted value before starting `codearts serve`.


## Service startup diagnostics

The service launcher now exports an explicit guest identity (`HOME=/root`, `USERPROFILE=/root`, `USER=root`, `LOGNAME=root`) and prints the effective guest working directory, real path of `/workspace`, and the `settings.json` enabled value before invoking the official CLI. If the service exits, the app appends the latest `kernel-codeartsdoer-incognito` log tail to the service log, with configured credentials redacted. This is intended to distinguish an Android-side settings write from the configuration actually visible inside the PRoot guest.

## Upgrade and signing behavior

The previous CI used the automatically generated debug keystore from each ephemeral GitHub runner. Those keys differ between runs, so Android correctly rejected an APK signed by a different key as an update.

The build now caches `~/.android/debug.keystore` under a fixed GitHub Actions cache key. The debug APK therefore keeps the same signing certificate across future successful CI runs. This is a DEBUG-only signing key and must not be reused for production distribution.

Because earlier APKs were already signed with runner-specific keys, the new build uses the separate package id `dev.codearts.mobile.stable`. Install it alongside the old `dev.codearts.mobile.debug` app; **do not uninstall the old app before the new one works**. Android keeps the old app and its private data intact. The stable app starts with a fresh private runtime, so it will download its own Ubuntu/CLI and you must enter AK/SK again. Once the stable app works, you can remove the old app. Subsequent stable APKs are signed with the cached key and will install as normal in-place updates.


CI now explicitly configures the debug variant to use the cached `~/.android/debug.keystore` with alias `androiddebugkey`. Before publishing, the workflow compares the keystore certificate fingerprint with the final APK signer fingerprint and verifies the application ID. A mismatch fails the build instead of publishing an APK that would conflict during updates.

Builds #117 and #118 predated this explicit binding and are not the final signer baseline. Use the first build that passes the keystore/APK fingerprint equality check as the stable installation baseline.
