# Runtime provisioning contract

## Android host runtime

The Android host executes an Android/Bionic ARM64 PRoot binary, not a glibc Linux binary.

- Main executable: `filesDir/runtime/bin/proot`
- Required guest loader: `filesDir/runtime/bin/loader`
- Optional 32-bit guest loader: `filesDir/runtime/bin/loader-m32`
- Package: pinned Android ARM64 release ZIP from `ahmed-alnassif/proot`
- SHA-256 is verified before extraction.

The PRoot package is downloaded on first launch; it is not embedded in the APK.

## Guest root filesystem

- Distribution: Canonical Ubuntu 24.04 Noble
- Architecture: ARM64 (`dpkg --print-architecture == arm64`)
- Location: `filesDir/runtime/rootfs`
- Required files: `/etc/os-release`, Bash and dpkg
- SHA-256 is verified before safe extraction and promotion.

The installer rejects absolute archive paths and paths that resolve outside the staging root. PRoot and rootfs directories are promoted separately so a failed component can be retried without downloading the other one again.

## First-run provisioning sequence

1. Download the pinned Android/Bionic ARM64 PRoot package over HTTPS and verify its SHA-256.
2. Extract and verify both `proot` and `loader`; preserve executable permissions.
3. Download the pinned Canonical Ubuntu 24.04 ARM64 OCI rootfs over HTTPS and verify its SHA-256.
4. Extract into an app-private staging directory; validate Ubuntu, Bash and dpkg; then promote it into the runtime directory.
5. Refresh the guest `/etc/resolv.conf` using DNS servers reported by Android (with public resolver fallback when Android reports none).
6. Copy `bootstrap-codearts.sh` into the guest and execute it through Android PRoot.
7. The guest bootstrap verifies Linux ARM64, dpkg arm64 and Ubuntu 24.04; installs prerequisites; downloads and executes the Huawei Cloud official CodeArts CLI installer; then verifies `codearts --version` and `codearts help`.
8. Verify the CLI executable at `/root/.codeartsdoer/installers/codearts`; then launch `codearts serve` on loopback port 4096 and load its page in Android WebView.

If bootstrap fails, the app retains the verified PRoot and rootfs. A retry only re-runs the missing CLI bootstrap rather than reinstalling the runtime.

## Pinned runtime sources

- PRoot Android ARM64 package: `ahmed-alnassif/proot` release `v26.10.08-a179d3e`, asset `proot-aarch64.zip`, SHA-256 `d621d71fb68bf07accbada37ffc4208cf4a963eed70916ee68f848cbd9555cc3`.
- Ubuntu 24.04 Noble OCI ARM64 rootfs: Canonical `partner-images.canonical.com/oci/noble/current/ubuntu-noble-oci-arm64-root.tar.gz`, SHA-256 `5a9ff44455967f63474d9dfa66950d9f21d7bdb5748527edc038b7d3c59286de`.
- Huawei Cloud CLI installer: regional official CodeArts CLI install script configured in `bootstrap-codearts.sh`. Authorization is a separate user step.
