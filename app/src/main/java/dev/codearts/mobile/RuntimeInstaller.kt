package dev.codearts.mobile

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class RuntimeInstaller(private val context: Context) {
    private val paths = RuntimeLayout.from(context)

    fun install(progress: (String) -> Unit = {}) {
        paths.runtimeDir.mkdirs()
        val staging = File(context.cacheDir, "ubuntu-runtime-staging").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val binStage = File(staging, "bin").apply { mkdirs() }
            val prootZip = File(staging, "proot-aarch64.zip")
            progress("下载 Android ARM64 PRoot…")
            downloadVerified(PROOT_URL, prootZip, PROOT_SHA256, progress)
            extractZipSafely(prootZip, binStage)
            val proot = File(binStage, "proot")
            require(proot.isFile && proot.length() > 32_000) { "PRoot 压缩包中缺少有效 proot 可执行文件" }
            require(proot.setExecutable(true, true)) { "无法设置 PRoot 执行权限" }

            val rootfsArchive = File(staging, "ubuntu-noble-arm64-root.tar.gz")
            progress("下载 Canonical Ubuntu 24.04 ARM64 rootfs…")
            downloadVerified(UBUNTU_URL, rootfsArchive, UBUNTU_SHA256, progress)
            val rootfsStage = File(staging, "rootfs").apply { mkdirs() }
            progress("正在解压 Ubuntu rootfs…")
            extractTarGzSafely(rootfsArchive, rootfsStage, progress)
            validateUbuntu(rootfsStage)

            progress("正在安装运行时文件…")
            val targetBin = File(paths.runtimeDir, "bin")
            val targetRootfs = paths.rootfs
            val oldBin = File(paths.runtimeDir, "bin.previous")
            val oldRootfs = File(paths.runtimeDir, "rootfs.previous")
            oldBin.deleteRecursively()
            oldRootfs.deleteRecursively()
            if (targetBin.exists()) check(targetBin.renameTo(oldBin)) { "无法备份旧 PRoot" }
            if (targetRootfs.exists()) check(targetRootfs.renameTo(oldRootfs)) { "无法备份旧 Ubuntu rootfs" }
            try {
                check(binStage.renameTo(targetBin)) { "无法安装 PRoot" }
                check(rootfsStage.renameTo(targetRootfs)) { "无法安装 Ubuntu rootfs" }
                check(File(targetBin, "proot").setExecutable(true, true)) { "PRoot 不可执行" }
                validateUbuntu(targetRootfs)
                oldBin.deleteRecursively()
                oldRootfs.deleteRecursively()
            } catch (error: Exception) {
                targetBin.deleteRecursively()
                targetRootfs.deleteRecursively()
                oldBin.renameTo(targetBin)
                oldRootfs.renameTo(targetRootfs)
                throw error
            }
            progress("Ubuntu 24.04 ARM64 运行时安装完成。")
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun downloadVerified(url: String, destination: File, expectedSha: String, progress: (String) -> Unit) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "CodeArtsAndroid/0.2")
        }
        try {
            require(connection.responseCode in 200..299) { "下载失败：HTTP ${connection.responseCode}" }
            val total = connection.contentLengthLong
            var count = 0L
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        require(count <= MAX_DOWNLOAD_BYTES) { "下载文件超过大小限制" }
                        output.write(buffer, 0, n)
                        if (total > 0 && count % (2L * 1024 * 1024) < n) {
                            progress("下载中：${count / 1024 / 1024} / ${total / 1024 / 1024} MB")
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        val actual = sha256(destination)
        require(actual.equals(expectedSha, ignoreCase = true)) {
            "SHA-256 校验失败：${destination.name}，期望 $expectedSha，实际 $actual"
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun extractZipSafely(archive: File, destination: File) {
        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val output = safeChild(destination, entry.name)
                if (entry.isDirectory) output.mkdirs() else {
                    output.parentFile?.mkdirs()
                    FileOutputStream(output).use { out -> zip.copyTo(out) }
                    output.setExecutable(entry.name == "proot" || entry.name == "loader" || entry.name == "loader-m32" || entry.name.endsWith("/loader"), true)
                }
                zip.closeEntry()
            }
        }
    }

    private fun extractTarGzSafely(archive: File, destination: File, progress: (String) -> Unit) {
        val pendingLinks = mutableListOf<Pair<File, String>>()
        TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(FileInputStream(archive)))).use { tar ->
            var entryCount = 0
            while (true) {
                val entry = tar.nextEntry ?: break
                val output = safeChild(destination, entry.name)
                when {
                    entry.isDirectory -> output.mkdirs()
                    entry.isSymbolicLink -> {
                        output.parentFile?.mkdirs()
                        val target = entry.linkName
                        require(target.isNotBlank() && !target.contains('\u0000')) { "非法符号链接" }
                        Files.createSymbolicLink(output.toPath(), java.nio.file.Paths.get(target))
                    }
                    entry.isLink -> pendingLinks += output to entry.linkName
                    entry.isFile -> {
                        output.parentFile?.mkdirs()
                        FileOutputStream(output).use { out -> tar.copyTo(out) }
                        output.setExecutable((entry.mode and 0b001001001) != 0, false)
                        output.setReadable((entry.mode and 0b100100100) != 0, false)
                        output.setWritable((entry.mode and 0b010010010) != 0, false)
                    }
                }
                entryCount++
                if (entryCount % 500 == 0) progress("解压 Ubuntu 文件：$entryCount")
            }
        }
        pendingLinks.forEach { (link, target) ->
            val resolved = safeChild(destination, target)
            require(resolved.exists()) { "rootfs hardlink 目标不存在：$target" }
            link.parentFile?.mkdirs()
            Files.createLink(link.toPath(), resolved.toPath())
        }
    }

    private fun safeChild(root: File, entryName: String): File {
        require(entryName.isNotBlank() && !entryName.startsWith("/") && !entryName.contains('\u0000')) {
            "压缩包包含非法路径"
        }
        val normalized = File(root, entryName).canonicalFile
        val base = root.canonicalFile
        require(normalized.toPath().startsWith(base.toPath())) { "压缩包路径越界：$entryName" }
        return normalized
    }

    private fun validateUbuntu(rootfs: File) {
        val osRelease = File(rootfs, "etc/os-release")
        require(osRelease.isFile) { "Ubuntu rootfs 缺少 /etc/os-release" }
        val text = osRelease.readText()
        require(text.lineSequence().any { it.trim() == "ID=ubuntu" }) { "下载的 rootfs 不是 Ubuntu" }
        require(text.lineSequence().any { it.trim() == "VERSION_ID=\"24.04\"" }) { "Ubuntu 版本不是 24.04" }
        require(File(rootfs, "bin/bash").exists() || File(rootfs, "usr/bin/bash").exists()) { "Ubuntu rootfs 缺少 bash" }
        require(File(rootfs, "usr/bin/dpkg").exists() || File(rootfs, "bin/dpkg").exists()) { "Ubuntu rootfs 缺少 dpkg" }
    }

    companion object {
        const val PROOT_URL = "https://github.com/ahmed-alnassif/proot/releases/download/v26.10.08-a179d3e/proot-aarch64.zip"
        const val PROOT_SHA256 = "d621d71fb68bf07accbada37ffc4208cf4a963eed70916ee68f848cbd9555cc3"
        const val UBUNTU_URL = "https://partner-images.canonical.com/oci/noble/current/ubuntu-noble-oci-arm64-root.tar.gz"
        const val UBUNTU_SHA256 = "5a9ff44455967f63474d9dfa66950d9f21d7bdb5748527edc038b7d3c59286de"
        private const val MAX_DOWNLOAD_BYTES = 256L * 1024 * 1024
    }
}
