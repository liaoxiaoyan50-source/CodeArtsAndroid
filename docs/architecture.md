# Architecture

```text
Android Activity
  └─ Android WebView
       └─ http://127.0.0.1:4097/
            └─ Official Huawei CodeArts CLI `serve` Web management page
                 └─ PRoot (Android/Bionic ARM64)
                      └─ Ubuntu 24.04 ARM64 rootfs
                           └─ Official CodeArts Agent CLI package
```

- WebView loads the local root page directly from the official CLI service. The APK does not package a replacement HTML/CSS/JavaScript workbench and does not intercept the root page or UI assets.
- Port 4097 is reserved for this app to avoid colliding with the user's existing OpenCode service on port 4096.
- WebView's main-frame navigation is restricted to loopback HTTP port 4097; external HTTPS links open in the system browser.
- The server binds to 127.0.0.1 only. The APK does not enable mDNS or wildcard CORS.
- Server credentials are generated per service session, inherited through the process environment, kept in memory, and redacted from logs.
- A narrow `/pty/shells` compatibility response remains in Android; all other pages and requests are handled by the official CLI server.
- PRoot fake-root behavior is not a kernel security boundary. Keep workspace mounts narrow.
- Web UI authentication and CLI tool sandbox behavior under PRoot still require device validation.
