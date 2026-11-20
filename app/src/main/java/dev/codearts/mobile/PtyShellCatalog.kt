package dev.codearts.mobile

import java.io.File

/**
 * Mirrors OpenCode's Shell.list() response shape for the Android-hosted Ubuntu guest.
 *
 * CodeArts CLI 26.11.11 currently lets GET /pty/shells fall through to its dynamic
 * /pty/:ptyID route. The CodeArts Web UI expects a list of shell options instead.
 */
internal object PtyShellCatalog {
    data class Item(
        val path: String,
        val name: String,
        val acceptable: Boolean,
    )

    private val fallbackPaths = listOf("/bin/bash", "/bin/zsh", "/bin/sh")
    private val guestPathDirectories = listOf(
        "usr/local/sbin",
        "usr/local/bin",
        "usr/sbin",
        "usr/bin",
        "sbin",
        "bin",
        "root/.codeartsdoer/installers",
    )

    fun list(rootfs: File): List<Item> {
        val configured = File(rootfs, "etc/shells")
            .takeIf(File::isFile)
            ?.readLines(Charsets.UTF_8)
            .orEmpty()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.startsWith("/") }

        val paths = (configured.ifEmpty { fallbackPaths }).distinct()
        return paths.mapNotNull { shellPath ->
            val normalized = normalizeGuestAbsolutePath(shellPath) ?: return@mapNotNull null
            val shellFile = File(rootfs, normalized.removePrefix("/"))
            if (!shellFile.isFile) return@mapNotNull null

            val basename = normalized.substringAfterLast('/')
            val resolvableByName = guestPathDirectories.any { directory ->
                File(rootfs, "$directory/$basename").isFile
            }
            val name = if (resolvableByName) basename else normalized
            Item(
                path = normalized,
                name = name,
                acceptable = basename !in DENIED_SHELL_NAMES,
            )
        }
    }

    private fun normalizeGuestAbsolutePath(path: String): String? {
        if (!path.startsWith("/") || path.contains('\u0000')) return null
        val components = path.split('/').filter { it.isNotEmpty() }
        if (components.any { it == "." || it == ".." }) return null
        return if (components.isEmpty()) "/" else "/" + components.joinToString("/")
    }

    private val DENIED_SHELL_NAMES = setOf("fish", "nu")
}
