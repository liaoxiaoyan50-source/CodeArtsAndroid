package dev.codearts.mobile

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PtyShellCompatibilityTest {
    @Test fun returnsOnlyInstalledShellsFromEtcShellsAndPreservesOrder() {
        val root = Files.createTempDirectory("codearts-pty-shells").toFile()
        try {
            val etc = File(root, "etc").apply { mkdirs() }
            File(etc, "shells").writeText(
                "# valid shells\n/bin/bash\n/bin/sh\n# duplicate\n/bin/bash\n/bin/missing\n",
            )
            listOf("bash", "sh").forEach { name ->
                File(root, "bin/$name").apply {
                    parentFile!!.mkdirs()
                    writeText("#!/bin/sh\n")
                    setExecutable(true)
                }
            }

            val shells = PtyShellCatalog.list(root)

            assertEquals(listOf("/bin/bash", "/bin/sh"), shells.map { it.path })
            assertEquals(listOf("bash", "sh"), shells.map { it.name })
            assertTrue(shells.all { it.acceptable })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun marksFishAndNuAsUnacceptableLikeOpenCodeShellCatalog() {
        val root = Files.createTempDirectory("codearts-pty-denied-shells").toFile()
        try {
            File(root, "etc").mkdirs()
            File(root, "etc/shells").writeText("/usr/bin/fish\n/usr/bin/nu\n/usr/bin/bash\n")
            listOf("fish", "nu", "bash").forEach { name ->
                File(root, "usr/bin/$name").apply {
                    parentFile!!.mkdirs()
                    writeText("#!/bin/sh\n")
                    setExecutable(true)
                }
            }

            val shells = PtyShellCatalog.list(root)

            assertEquals(listOf(false, false, true), shells.map { it.acceptable })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun fallsBackToKnownUnixShellsWhenEtcShellsIsMissing() {
        val root = Files.createTempDirectory("codearts-pty-shells-fallback").toFile()
        try {
            listOf("bash", "sh").forEach { name ->
                File(root, "bin/$name").apply {
                    parentFile!!.mkdirs()
                    writeText("#!/bin/sh\n")
                    setExecutable(true)
                }
            }

            assertEquals(
                listOf("/bin/bash", "/bin/sh"),
                PtyShellCatalog.list(root).map { it.path },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun usesFullPathAsNameWhenShellCannotBeResolvedThroughGuestPath() {
        val root = Files.createTempDirectory("codearts-pty-shell-name").toFile()
        try {
            File(root, "etc").mkdirs()
            File(root, "etc/shells").writeText("/opt/custom-shell\n")
            File(root, "opt/custom-shell").apply {
                parentFile!!.mkdirs()
                writeText("#!/bin/sh\n")
                setExecutable(true)
            }

            val item = PtyShellCatalog.list(root).single()
            assertEquals("/opt/custom-shell", item.path)
            assertEquals("/opt/custom-shell", item.name)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun interceptsOnlyLocalGetPtyShellsEndpoint() {
        assertTrue(
            PtyShellApiCompatibility.shouldIntercept(
                method = "GET",
                scheme = "http",
                host = "127.0.0.1",
                port = 4097,
                path = "/pty/shells",
            ),
        )
        assertTrue(
            PtyShellApiCompatibility.shouldIntercept(
                method = "GET",
                scheme = "http",
                host = "localhost",
                port = 4097,
                path = "/pty/shells",
            ),
        )
        assertFalse(
            PtyShellApiCompatibility.shouldIntercept(
                method = "GET",
                scheme = "http",
                host = "127.0.0.1",
                port = 4096,
                path = "/pty/shells",
            ),
        )
        assertFalse(
            PtyShellApiCompatibility.shouldIntercept(
                method = "POST",
                scheme = "http",
                host = "127.0.0.1",
                port = 4097,
                path = "/pty/shells",
            ),
        )
        assertFalse(
            PtyShellApiCompatibility.shouldIntercept(
                method = "GET",
                scheme = "http",
                host = "127.0.0.1",
                port = 4097,
                path = "/pty/pty_123",
            ),
        )
        assertFalse(
            PtyShellApiCompatibility.shouldIntercept(
                method = "GET",
                scheme = "https",
                host = "127.0.0.1",
                port = 4097,
                path = "/pty/shells",
            ),
        )
        assertFalse(
            PtyShellApiCompatibility.shouldIntercept(
                method = "GET",
                scheme = "http",
                host = "192.168.1.2",
                port = 4097,
                path = "/pty/shells",
            ),
        )
    }
}
