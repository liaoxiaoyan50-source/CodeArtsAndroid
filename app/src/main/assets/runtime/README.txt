Runtime provisioning is performed by the Android app on first launch.

- Android/Bionic ARM64 PRoot package is downloaded, SHA-256 verified and installed under filesDir/runtime/bin (proot + loader).
- Canonical Ubuntu 24.04 ARM64 rootfs is downloaded, SHA-256 verified and extracted under filesDir/runtime/rootfs.
- bootstrap-codearts-runtime.sh invokes bootstrap-codearts.sh inside Ubuntu through PRoot.
- The guest bootstrap installs and verifies the official Huawei Cloud CodeArts CLI.
- The app starts codearts serve on 127.0.0.1:4096 and Android WebView displays the official local web management page.

The APK does not bundle PRoot, Ubuntu rootfs or the CodeArts CLI. First launch requires network access and sufficient app-private storage.
See docs/runtime-package.md.
