package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeManifestTest {
    @Test fun ubuntuRuntimeIsPinnedToAnImmutableCanonicalNobleArm64Build() {
        val url = RuntimeInstaller.UBUNTU_URL
        assertTrue(url.startsWith("https://partner-images.canonical.com/oci/noble/"))
        assertTrue(url.endsWith("/ubuntu-noble-oci-arm64-root.tar.gz"))
        // The mutable /current/ alias is republished upstream and would silently break the fixed SHA-256.
        assertTrue("must not use the mutable /current/ alias", !url.contains("/current/"))
        val build = url.removePrefix("https://partner-images.canonical.com/oci/noble/").substringBefore('/')
        assertTrue("must pin a dated build: $build", build.length >= 8 && build.take(8).all { it.isDigit() })
        assertTrue(
            "SHA-256 must be a full lowercase digest",
            RuntimeInstaller.UBUNTU_SHA256.length == 64 &&
                RuntimeInstaller.UBUNTU_SHA256.all { it in '0'..'9' || it in 'a'..'f' },
        )
    }

    @Test fun prootRuntimeIsPinnedToAnArm64ReleaseAsset() {
        assertTrue(RuntimeInstaller.PROOT_URL.contains("/releases/download/v26.10.08-a179d3e/"))
        assertTrue(RuntimeInstaller.PROOT_URL.endsWith("/proot-aarch64.zip"))
        assertEquals(64, RuntimeInstaller.PROOT_SHA256.length)
    }
}
