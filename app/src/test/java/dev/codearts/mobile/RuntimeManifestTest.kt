package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeManifestTest {
    @Test fun ubuntuRuntimeIsPinnedToCanonicalNobleArm64Rootfs() {
        assertTrue(RuntimeInstaller.UBUNTU_URL.startsWith("https://partner-images.canonical.com/oci/noble/"))
        assertTrue(RuntimeInstaller.UBUNTU_URL.endsWith("ubuntu-noble-oci-arm64-root.tar.gz"))
        assertEquals(64, RuntimeInstaller.UBUNTU_SHA256.length)
    }

    @Test fun prootRuntimeIsPinnedToAnArm64ReleaseAsset() {
        assertTrue(RuntimeInstaller.PROOT_URL.contains("/releases/download/v26.10.08-a179d3e/"))
        assertTrue(RuntimeInstaller.PROOT_URL.endsWith("/proot-aarch64.zip"))
        assertEquals(64, RuntimeInstaller.PROOT_SHA256.length)
    }

    @Test fun prootMirrorIsAPinnedHttpsAssetOutsideGitHub() {
        assertTrue(RuntimeInstaller.PROOT_MIRROR_URL.startsWith("https://"))
        assertTrue(!RuntimeInstaller.PROOT_MIRROR_URL.contains("github.com"))
        assertTrue(RuntimeInstaller.PROOT_MIRROR_URL != RuntimeInstaller.PROOT_URL)
    }
}