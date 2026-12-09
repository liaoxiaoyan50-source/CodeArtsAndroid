package dev.codearts.mobile

import android.content.Context
import android.net.ConnectivityManager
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

    /**
     * Installs only missing components. A failed CLI bootstrap can therefore be retried
     * without downloading and extracting the PRoot binary and Ubuntu rootfs again.
     */
    fun install(progress: (String) -> Unit = {}) {
        paths.runtimeDir.mkdirs()
        paths.prootTmp.mkdirs()
        val staging = File(context.cacheDir, "codearts-runtime-staging").apply {
            deleteRecursively()
            mkdirs()
        }

        paths.installLog.writeText("CodeArtsAndroid runtime setup started\n", Charsets.UTF_8)
        val report: (String) -> Unit = { message ->
            paths.installLog.appendText(message + "\n", Charsets.UTF_8)
            progress(message)
        }

        try {
            if (!isProotReady()) {
                installProot(staging, report)
            } else {
                report("Android ARM64 PRoot 已就绪，跳过下载。")
            }

            if (!isUbuntuReady()) {
                installUbuntu(staging, report)
            } else {
                report("Ubuntu 24.04 ARM64 已就绪，跳过下载。")
            }

            validateUbuntu(paths.rootfs)
            GuestNetworkConfig.refresh(context, paths.rootfs)
            report("已刷新 Ubuntu DNS 配置。")

            if (!isCodeArtsCliReady()) {
                installCodeArtsCli(report)
            } else {
                report("官方 CodeArts CLI 已安装，跳过初始化。")
            }

            check(isCodeArtsCliReady()) {
                "官方 CodeArts CLI 初始化完成后仍未找到可执行文件：${cliFile().path}"
            }
            report("PRoot、Ubuntu 24.04 和 CodeArts CLI 均已就绪。")
        } catch (error: Exception) {
            paths.installLog.appendText(
                "INSTALLATION FAILED: ${error.javaClass.name}: ${error.message}\n" +
                    error.stackTraceToString() + "\n",
                Charsets.UTF_8,
            )
            throw error
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun isProotReady(): Boolean =
        paths.proot.isFile && paths.proot.canExecute() &&
            paths.prootLoader.isFile && paths.prootLoader.canExecute()

    private fun isUbuntuReady(): Boolean =
        runCatching { validateUbuntu(paths.rootfs) }.isSuccess

    private fun isCodeArtsCliReady(): Boolean =
        cliFile().let { it.isFile && it.canExecute() }

    private fun cliFile(): File =
        File(paths.rootfs, "root/.codeartsdoer/installers/codearts")

    private fun installProot(staging: File, progress: (String) -> Unit) {
        val binStage = File(staging, "bin-stage").apply {
            deleteRecursively()
            mkdirs()
        }
        val archive = File(staging, "proot-aarch64.zip")
        progress("下载 Android/Bionic ARM64 PRoot…")
        downloadVerifiedWithFallback(
            listOf(PROOT_URL, PROOT_MIRROR_URL),
            archive,
            PROOT_SHA256,
            progress,
        )
        extractZipSafely(archive, binStage)
        validateProot(binStage)

        val target = File(paths.runtimeDir, "bin")
        replaceDirectory(
            staged = binStage,
            target = target,
            backup = File(paths.runtimeDir, "bin.previous"),
            label = "PRoot",
            validate = ::validateProot,
        )
        progress("Android ARM64 PRoot 和 loader 安装完成。")
    }

    private fun installUbuntu(staging: File, progress: (String) -> Unit) {
        val archive = File(staging, "ubuntu-noble-arm64-root.tar.gz")
        progress("下载 Canonical Ubuntu 24.04 ARM64 rootfs…")
        downloadVerified(UBUNTU_URL, archive, UBUNTU_SHA256, progress)
        val rootfsStage = File(staging, "rootfs-stage").apply {
            deleteRecursively()
            mkdirs()
        }
        progress("正在安全解压 Ubuntu rootfs…")
        extractTarGzSafely(archive, rootfsStage, progress)
        validateUbuntu(rootfsStage)

        replaceDirectory(
            staged = rootfsStage,
            target = paths.rootfs,
            backup = File(paths.runtimeDir, "rootfs.previous"),
            label = "Ubuntu rootfs",
            validate = ::validateUbuntu,
        )
        progress("Ubuntu 24.04 ARM64 rootfs 安装完成。")
    }

    private fun installCodeArtsCli(progress: (String) -> Unit) {
        check(isProotReady()) { "PRoot 主程序或 loader 缺失，无法初始化 CodeArts CLI。" }
        validateUbuntu(paths.rootfs)
        check(paths.bootstrapLauncher.isFile && paths.bootstrapLauncher.canExecute()) {
            "PRoot bootstrap 启动脚本缺失：${paths.bootstrapLauncher.path}"
        }
        check(paths.bootstrapScript.isFile) {
            "官方 CodeArts CLI 初始化脚本缺失：${paths.bootstrapScript.path}"
        }

        val nativeLibraryDir = File(context.applicationInfo.nativeLibraryDir).canonicalFile
        check(paths.prootLoader.isFile && paths.prootLoader.canExecute()) {
            "APK 未包含可执行的 PRoot guest loader：${paths.prootLoader.path}。请重新安装包含 libproot-loader.so 的 APK。"
        }
        check(paths.prootLoader.canonicalFile.parentFile == nativeLibraryDir) {
            "PRoot guest loader 必须位于 APK nativeLibraryDir：${nativeLibraryDir.path}"
        }
        progress("Android PRoot guest loader：${paths.prootLoader.absolutePath}")
        progress("正在通过 Android linker64 启动 PRoot，并使用 nativeLibraryDir loader 执行 Ubuntu ELF…")
        val process = ProcessBuilder("/system/bin/sh", paths.bootstrapLauncher.absolutePath)
            .redirectErrorStream(true)
            .apply {
                environment().apply {
                    put("PROOT_BIN", paths.proot.absolutePath)
                    put("PROOT_LOADER", paths.prootLoader.absolutePath)
                    put("ROOTFS_DIR", paths.rootfs.absolutePath)
                    put("BOOTSTRAP_SCRIPT", paths.bootstrapScript.absolutePath)
                    put("PROOT_TMP_DIR", paths.prootTmp.absolutePath)
                }
            }
            .start()

        try {
            process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    val message = line.trim()
                    if (message.isNotEmpty()) progress(message.take(MAX_PROGRESS_LINE_LENGTH))
                }
            }
            val exitCode = process.waitFor()
            check(exitCode == 0) {
                "CodeArts CLI 官方安装脚本执行失败（exit=$exitCode）。请检查网络连接和运行时安装日志后重试。"
            }
        } catch (error: Exception) {
            if (process.isAlive) process.destroyForcibly()
            throw error
        }
    }

    private fun replaceDirectory(
        staged: File,
        target: File,
        backup: File,
        label: String,
        validate: (File) -> Unit,
    ) {
        backup.deleteRecursively()
        val hadPrevious = target.exists()
        if (hadPrevious) check(target.renameTo(backup)) { "无法备份旧 $label" }

        try {
            check(staged.renameTo(target)) { "无法安装 $label" }
            validate(target)
            backup.deleteRecursively()
        } catch (error: Exception) {
            target.deleteRecursively()
            if (hadPrevious) {
                check(backup.renameTo(target)) { "$label 安装失败，且无法恢复旧版本：${backup.path}" }
            }
            throw error
        }
    }

    /**
     * Tries the pinned GitHub release first, then a CDN mirror of the exact same
     * archive. Devices in mainland China frequently cannot resolve github.com
     * during first-run setup; the SHA-256 check makes the mirror byte-equivalent.
     */
    private fun downloadVerifiedWithFallback(
        urls: List<String>,
        destination: File,
        expectedSha: String,
        progress: (String) -> Unit,
    ) {
        val failures = mutableListOf<String>()
        for ((index, url) in urls.withIndex()) {
            try {
                downloadVerified(url, destination, expectedSha, progress)
                return
            } catch (error: Exception) {
                failures += "地址 ${index + 1}（${url.substringBefore('?')}）：${error.message}"
                progress("下载地址 ${index + 1}/${urls.size} 失败：${error.message}；尝试下一个镜像。")
            }
        }
        throw java.io.IOException("所有 PRoot 下载地址均失败：${failures.joinToString("；")}")
    }

    private fun downloadVerified(
        url: String,
        destination: File,
        expectedSha: String,
        progress: (String) -> Unit,
    ) {
        val partial = File(destination.parentFile, destination.name + ".part")
        RetryExecutor.run(
            maxAttempts = DOWNLOAD_ATTEMPTS,
            delayMillis = { failedAttempt -> DOWNLOAD_RETRY_BASE_DELAY_MS shl (failedAttempt - 1) },
            operation = { attempt ->
                partial.delete()
                progress("下载尝试 $attempt/$DOWNLOAD_ATTEMPTS：${destination.name}")
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 120_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "CodeArtsAndroid/0.3")
                    setRequestProperty("Accept-Encoding", "identity")
                }
                try {
                    val status = connection.responseCode
                    if (status !in 200..299) {
                        throw java.io.IOException("下载失败：HTTP $status")
                    }
                    val total = connection.contentLengthLong
                    var count = 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(partial).use { output ->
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
                            output.fd.sync()
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                val actual = sha256(partial)
                if (!actual.equals(expectedSha, ignoreCase = true)) {
                    throw java.io.IOException(
                        "SHA-256 校验失败：${destination.name}，期望 $expectedSha，实际 $actual",
                    )
                }
                destination.delete()
                check(partial.renameTo(destination)) { "无法保存已校验的下载文件：${destination.path}" }
                progress("下载完成并通过 SHA-256 校验：${destination.name}")
                Unit
            },
        )
        partial.delete()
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
                if (entry.isDirectory) {
                    output.mkdirs()
                } else {
                    output.parentFile?.mkdirs()
                    FileOutputStream(output).use { out -> zip.copyTo(out) }
                    val executable = entry.name == "proot" ||
                        entry.name == "loader" ||
                        entry.name == "loader-m32" ||
                        entry.name.endsWith("/loader")
                    if (executable) check(output.setExecutable(true, true)) {
                        "无法设置 PRoot 组件执行权限：${entry.name}"
                    }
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

        RootfsHardLinks.materialize(destination, pendingLinks)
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

    private fun validateProot(binDir: File) {
        val proot = File(binDir, "proot")
        val loader = File(binDir, "loader")
        require(proot.isFile && proot.length() > 32_000) { "PRoot 包中缺少有效 Android ARM64 proot 可执行文件" }
        require(loader.isFile && loader.length() > 0) { "PRoot 包中缺少 loader 组件" }
        require(proot.canExecute()) { "PRoot 主程序不可执行" }
        require(loader.canExecute()) { "PRoot loader 不可执行" }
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
        // Byte-identical CDN mirror (verified SHA-256) used when github.com cannot
        // be resolved on the device network.
        const val PROOT_MIRROR_URL = "https://aka.doubaocdn.com/s/rRYJCfRTgD"
        // Pin the dated Canonical build, never the mutable /current/ alias: Canonical
        // republishes noble/current/ on every refresh, so a fixed SHA-256 below would
        // fail verification after each upstream rebuild (observed 2026-12-02).
        const val UBUNTU_URL = "https://partner-images.canonical.com/oci/noble/20261202.1/ubuntu-noble-oci-arm64-root.tar.gz"
        const val UBUNTU_SHA256 = "eaa62aabca4714313ad7e95e82a9f912a58ff61fca4e898a8fc19c8928a2ebbf"
        private const val MAX_DOWNLOAD_BYTES = 256L * 1024 * 1024
        private const val DOWNLOAD_ATTEMPTS = 4
        private const val DOWNLOAD_RETRY_BASE_DELAY_MS = 1_500L
        private const val MAX_PROGRESS_LINE_LENGTH = 180
    }
}

/** Keep the PRoot guest's resolver in sync with the Android network. */
object GuestNetworkConfig {
    fun refresh(context: Context, rootfs: File) {
        val linkProperties = context.getSystemService(ConnectivityManager::class.java)
            ?.let { manager -> manager.activeNetwork?.let(manager::getLinkProperties) }
        val detectedServers = linkProperties?.dnsServers.orEmpty()
            .filterNot { it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress }
            .mapNotNull { it.hostAddress?.substringBefore('%') }
            .distinct()

        // Android may expose no active DNS servers while a network is switching.
        // Public resolvers keep first-run apt/CLI installation functional in that case.
        val servers = detectedServers.ifEmpty { listOf("1.1.1.1", "8.8.8.8") }
        val resolver = File(rootfs, "etc/resolv.conf")
        resolver.parentFile?.mkdirs()
        Files.deleteIfExists(resolver.toPath())
        resolver.writeText(
            servers.joinToString(separator = "\n", postfix = "\n") { "nameserver $it" } +
                "options timeout:2 attempts:2\n",
        )
    }
}