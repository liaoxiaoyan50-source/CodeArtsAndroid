# Runtime payload contract

## PRoot executable

The executable at Android `nativeLibraryDir/libproot.so` must be an Android/Bionic ARM64 binary, packaged from `app/src/main/jniLibs/arm64-v8a/libproot.so`. Do not use a glibc Linux ARM64 binary as the Android host executable. The chosen build must support `--link2symlink`, `--kill-on-exit`, `-0`, `-r`, `-b`, and `-w`.

## Guest root filesystem

The first rootfs targets are Debian 12 ARM64 or Ubuntu 24.04 ARM64, with `dpkg --print-architecture == arm64`, glibc and a valid `/etc/os-release`.

## Provisioning sequence (next implementation stage)

1. Download a pinned rootfs over HTTPS into an app-private staging directory.
2. Verify SHA-256 from a versioned runtime manifest.
3. Reject absolute paths and `..` traversal entries before extraction.
4. Extract into staging and verify `/etc/os-release` and `/bin/sh`.
5. Atomically move the rootfs into the app runtime directory.
6. Verify the Android/Bionic PRoot executable and required options.
7. Run `bootstrap-codearts.sh` inside the guest; it checks ARM64 and distro before installing the official CLI.
8. Verify CLI help/version, then inspect the real `codearts serve` Web page on device.

The current revision does not yet bundle PRoot or rootfs and does not implement automatic rootfs provisioning.


## Pinned runtime sources

- PRoot Android ARM64 package: `ahmed-alnassif/proot` release `v26.10.08-a179d3e`, asset `proot-aarch64.zip`, SHA-256 `d621d71fb68bf07accbada37ffc4208cf4a963eed70916ee68f848cbd9555cc3`.
- Ubuntu 24.04 Noble OCI ARM64 rootfs: Canonical `partner-images.canonical.com/oci/noble/current/ubuntu-noble-oci-arm64-root.tar.gz`, SHA-256 `5a9ff44455967f63474d9dfa66950d9f21d7bdb5748527edc038b7d3c59286de`.
- Both downloads are verified before extraction. The rootfs is installed into an app-private staging directory and promoted only after validation.
