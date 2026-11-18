# Architecture

```text
Android Activity
  └─ Android WebView
       └─ http://127.0.0.1:4096/
            └─ Huawei CodeArts CLI serve
                 └─ PRoot (Android/Bionic ARM64)
                      └─ Debian/Ubuntu ARM64 rootfs
                           └─ Official CodeArts CLI package
```

- The app UI is the official local CodeArts web management page, not a terminal emulator.
- WebView's main-frame navigation is restricted to loopback HTTP port 4096; external HTTPS links open in the system browser.
- The server binds to 127.0.0.1 only. The APK does not enable mDNS or wildcard CORS.
- Server credentials are generated per service session, inherited through the process environment, kept in memory, and redacted from logs.
- PRoot fake-root behavior is not a kernel security boundary. Keep workspace mounts narrow.
- Real Web UI authentication and CLI tool sandbox behavior under PRoot require device validation.
