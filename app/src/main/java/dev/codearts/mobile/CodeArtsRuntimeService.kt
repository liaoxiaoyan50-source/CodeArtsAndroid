package dev.codearts.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import androidx.core.app.NotificationCompat
import android.widget.Toast
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CodeArtsRuntimeService : Service() {
    private val watcher = Executors.newSingleThreadExecutor()
    @Volatile private var process: Process? = null
    private val stopping = AtomicBoolean(false)
    private val apiContractExportStarted = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRuntime()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startForegroundCompat(buildNotification())
        if (process?.isAlive == true) return START_STICKY
        startRuntime()
        return START_STICKY
    }

    private fun startRuntime() {
        val paths = RuntimeLayout.ensureDirectories(this)
        val missing = RuntimeLayout.missingRequirements(paths)
        if (missing.isNotEmpty()) {
            RuntimeStatus.lastError = "运行环境尚未安装：" + missing.joinToString("；")
            stopSelf()
            return
        }

        val workspaceTrustSettings = CodeArtsWorkspaceTrustSettings.settingsFile(paths.rootfs)
        val trustConfirmationRequired = runCatching {
            CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(
                workspaceTrustSettings,
                CodeArtsWorkspaceTrustSettings.GUEST_WORKSPACE_PATH,
            )
        }.getOrElse { error ->
            RuntimeStatus.lastError = "无法读取 CodeArts 工作区信任设置：${error.message}"
            RuntimeStatus.lastExitCode = 1
            stopSelf()
            return
        }
        if (trustConfirmationRequired) {
            RuntimeStatus.lastError =
                "CodeArts CLI 的 /workspace 尚未加入 security.trustedFolders，或旧版受限模式仍开启。请在应用界面确认只信任 /workspace。"
            RuntimeStatus.lastExitCode = 0
            stopSelf()
            return
        }

        val cliCredentials = CodeArtsCredentialVault.load(this)
        if (cliCredentials == null) {
            RuntimeStatus.lastError = "未配置 CodeArts CLI AK/SK。请在应用中点击“配置认证”并保存。"
            RuntimeStatus.lastExitCode = 0
            stopSelf()
            return
        }

        // Replace stale output on each launch so trust/auth failures from an earlier
        // attempt cannot be mistaken for the current service startup.
        runCatching {
            workspaceTrustSettings.parentFile?.mkdirs()
            paths.log.parentFile?.mkdirs()
            FileOutputStream(paths.log, false).use { output ->
                output.write(
                    buildString {
                        appendLine("=== CodeArts service startup diagnostics ===")
                        appendLine("Started: ${java.time.Instant.now()}")
                        appendLine("CLI home: /root/.codeartsdoer")
                        appendLine("Workspace: /workspace")
                        appendLine("Trust settings: ${workspaceTrustSettings.absolutePath}")
                        val legacyRestricted = CodeArtsWorkspaceTrustSettings.isRestrictedModeEnabled(workspaceTrustSettings)
                        val folderTrustEnabled = CodeArtsWorkspaceTrustSettings.isFolderTrustEnabled(workspaceTrustSettings)
                        val workspaceTrusted = CodeArtsWorkspaceTrustSettings.isWorkspaceTrusted(
                            workspaceTrustSettings,
                            CodeArtsWorkspaceTrustSettings.GUEST_WORKSPACE_PATH,
                        )
                        appendLine("Legacy restricted mode enabled: $legacyRestricted")
                        appendLine("security.folderTrust.enabled: $folderTrustEnabled")
                        appendLine("security.trustedFolders contains /workspace: $workspaceTrusted")
                        appendLine("Expected: legacy enabled=false; folderTrust enabled=true; /workspace listed")
                    }.toByteArray(Charsets.UTF_8),
                )
            }
        }.onFailure { error ->
            RuntimeStatus.lastError = "无法写入服务诊断日志：${error.message}"
            RuntimeStatus.lastExitCode = 1
            stopSelf()
            return
        }

        stopping.set(false)
        apiContractExportStarted.set(false)
        RuntimeStatus.lastError = null
        RuntimeStatus.lastExitCode = null
        val (username, password) = ServerSession.create()
        try {
            val builder = ProcessBuilder("/system/bin/sh", paths.launcher.absolutePath)
                .redirectErrorStream(true)
            builder.environment().apply {
                put("PROOT_BIN", paths.proot.absolutePath)
                put("PROOT_LOADER", paths.prootLoader.absolutePath)
                put("ROOTFS_DIR", paths.rootfs.absolutePath)
                put("WORKSPACE_DIR", paths.workspace.absolutePath)
                put("PROOT_TMP_DIR", paths.prootTmp.absolutePath)
                put("CODEARTS_SERVER_USERNAME", username)
                put("CODEARTS_SERVER_PASSWORD", password)
                cliCredentials.toEnvironment().forEach { (key, value) -> put(key, value) }
            }
            val child = builder.start()
            process = child
            RuntimeStatus.startedAtMillis = System.currentTimeMillis()
            val outputReader = consumeOutput(
                child,
                paths.log,
                username,
                password,
                cliCredentials.accessKey,
                cliCredentials.secretKey,
            )
            exportLocalApiContractWhenReady(
                rootfs = paths.rootfs,
                logFile = paths.log,
                username = username,
                password = password,
                secrets = listOf(username, password, cliCredentials.accessKey, cliCredentials.secretKey),
            )
            watcher.execute {
                val exitCode = runCatching { child.waitFor() }.getOrDefault(-1)
                runCatching { outputReader.join(5_000) }
                if (!stopping.get()) {
                    appendPostExitDiagnostics(
                        logFile = paths.log,
                        rootfs = paths.rootfs,
                        secrets = listOf(password, username, cliCredentials.accessKey, cliCredentials.secretKey),
                    )
                    RuntimeStatus.lastExitCode = exitCode
                    RuntimeStatus.lastError = "CodeArts 服务已退出（exit=$exitCode），请查看应用日志。"
                    ServerSession.clear()
                    stopSelf()
                }
            }
        } catch (error: Exception) {
            ServerSession.clear()
            RuntimeStatus.lastError = "启动失败：${error.javaClass.simpleName}: ${error.message}"
            stopSelf()
        }
    }

    private fun exportLocalApiContractWhenReady(
        rootfs: java.io.File,
        logFile: java.io.File,
        username: String,
        password: String,
        secrets: List<String>,
    ) {
        if (!apiContractExportStarted.compareAndSet(false, true)) return
        Thread({
            val dataDir = java.io.File(rootfs, "root/.codeartsdoer/cli-data")
            val contractFile = java.io.File(dataDir, "codearts-openapi.raw")
            val generatedVersion = java.io.File(dataDir, "codearts-openapi.version")
            val currentVersion = java.io.File(dataDir, "codearts-openapi.current-version")
            val deadline = System.currentTimeMillis() + API_CONTRACT_EXPORT_WAIT_MILLIS

            while (!stopping.get() && System.currentTimeMillis() < deadline) {
                val current = runCatching { currentVersion.readText(Charsets.UTF_8).trim() }.getOrDefault("")
                val generated = runCatching { generatedVersion.readText(Charsets.UTF_8).trim() }.getOrDefault("")
                if (current.isNotBlank() && current == generated && contractFile.isFile && contractFile.length() > 0L) {
                    val destination = CodeArtsApiContractExporter.exportToDownloads(this, contractFile, secrets)
                    val message = if (destination != null) {
                        "CodeArts 本地 API 契约已脱敏导出：$destination"
                    } else {
                        "CodeArts API 契约已生成，但安全校验/下载导出未完成；原始文件仍保留在应用私有运行目录。"
                    }
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
                    }
                    inspectOriginalWebUi(logFile, username, password, secrets)
                    return@Thread
                }
                try {
                    Thread.sleep(API_CONTRACT_EXPORT_POLL_MILLIS)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
            if (!stopping.get()) {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(
                        applicationContext,
                        "本地 API 契约暂未导出；CodeArts 服务不受影响，可稍后重启应用重试。",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                inspectOriginalWebUi(logFile, username, password, secrets)
            }
        }, "codearts-api-contract-export").apply {
            isDaemon = true
            start()
        }
    }

    private fun inspectOriginalWebUi(
        logFile: java.io.File,
        username: String,
        password: String,
        secrets: List<String>,
    ) {
        val result = runCatching {
            CodeArtsWebUiContractInspector.inspect(username, password)
        }
        val report = result.fold(
            onSuccess = { inventory ->
                val formatted = CodeArtsWebUiContractInspector.formatReport(inventory)
                val safeReport = CredentialLogRedactor.redact(formatted, secrets)
                val destination = runCatching {
                    CodeArtsWebUiInventoryExporter.exportToDownloads(this, safeReport)
                }.getOrNull()
                if (destination != null) {
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(
                            applicationContext,
                            "原 Web UI API 路由盘点已导出：$destination",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    formatted + buildString { appendLine("Export: $destination") }
                } else {
                    formatted + buildString { appendLine("Export unavailable; see app runtime log.") }
                }
            },
            onFailure = { error ->
                buildString {
                    appendLine("Original CodeArts Web UI API inventory")
                    appendLine("Inspection unavailable: ${error.javaClass.simpleName}: ${error.message}")
                }
            },
        )
        runCatching {
            OutputStreamWriter(FileOutputStream(logFile, true), Charsets.UTF_8).buffered().use { writer ->
                writer.newLine()
                writer.write(CredentialLogRedactor.redact(report, secrets))
            }
        }
    }

    private fun consumeOutput(
        child: Process,
        logFile: java.io.File,
        username: String,
        password: String,
        accessKey: String,
        secretKey: String,
    ): Thread {
        return Thread({
            runCatching {
                logFile.parentFile?.mkdirs()
                OutputStreamWriter(FileOutputStream(logFile, true), Charsets.UTF_8).buffered().use { writer ->
                    child.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { line ->
                            writer.write(CredentialLogRedactor.redact(line, listOf(password, username, accessKey, secretKey)))
                            writer.newLine()
                            writer.flush()
                        }
                    }
                }
            }
        }, "codearts-log-reader").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * The Android-side settings check cannot prove which HOME the nested CodeArts kernel
     * actually reads. Attach the effective post-exit flag and the newest internal kernel log
     * to the user-visible service log so the next report contains the real failure context.
     */
    private fun appendPostExitDiagnostics(
        logFile: java.io.File,
        rootfs: java.io.File,
        secrets: List<String>,
    ) {
        runCatching {
            val settingsFile = java.io.File(rootfs, "root/.codeartsdoer/cli-data/settings.json")
            val kernelLogDir = java.io.File(rootfs, "root/.codeartsdoer/cli-data/log")
            val latestKernelLog = kernelLogDir.listFiles()
                .orEmpty()
                .filter { it.isFile && it.name.startsWith("kernel-codeartsdoer-incognito") && it.extension == "log" }
                .maxByOrNull { it.lastModified() }

            OutputStreamWriter(FileOutputStream(logFile, true), Charsets.UTF_8).buffered().use { writer ->
                writer.newLine()
                writer.appendLine("=== Post-exit CodeArts diagnostics ===")
                writer.appendLine("Host-visible settings file: ${settingsFile.absolutePath}")
                val legacyRestricted = runCatching {
                    CodeArtsWorkspaceTrustSettings.isRestrictedModeEnabled(settingsFile)
                }.getOrNull()
                val folderTrustEnabled = runCatching {
                    CodeArtsWorkspaceTrustSettings.isFolderTrustEnabled(settingsFile)
                }.getOrNull()
                val workspaceTrusted = runCatching {
                    CodeArtsWorkspaceTrustSettings.isWorkspaceTrusted(
                        settingsFile,
                        CodeArtsWorkspaceTrustSettings.GUEST_WORKSPACE_PATH,
                    )
                }.getOrNull()
                writer.appendLine("Host-visible legacy restricted mode after exit: ${legacyRestricted ?: "unavailable"}")
                writer.appendLine("Host-visible security.folderTrust.enabled after exit: ${folderTrustEnabled ?: "unavailable"}")
                writer.appendLine("Host-visible trustedFolders contains /workspace after exit: ${workspaceTrusted ?: "unavailable"}")

                if (latestKernelLog == null) {
                    writer.appendLine("No kernel-codeartsdoer-incognito log file found.")
                } else {
                    writer.appendLine("Latest internal kernel log: ${latestKernelLog.name}")
                    writer.appendLine("--- last 180 kernel log lines (credentials redacted) ---")
                    val tail = latestKernelLog.readLines(Charsets.UTF_8).takeLast(180)
                    tail.forEach { line ->
                        writer.appendLine(CredentialLogRedactor.redact(line, secrets))
                    }
                    writer.appendLine("--- end kernel log ---")
                }
            }
        }
    }

    private fun stopRuntime(clearError: Boolean = true) {
        stopping.set(true)
        process?.let { child ->
            runCatching { child.destroy() }
            if (child.isAlive) runCatching { child.destroyForcibly() }
        }
        process = null
        ServerSession.clear()
        if (clearError) RuntimeStatus.lastError = null
    }

    override fun onDestroy() {
        stopRuntime(clearError = RuntimeStatus.lastError == null)
        watcher.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, CodeArtsRuntimeService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(
            this, 100, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("CodeArts 本地服务")
            .setContentText("本地 CodeArts Web 管理服务：127.0.0.1:4097")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "停止服务", pending)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else startForeground(NOTIFICATION_ID, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_LOW,
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_START = "dev.codearts.mobile.action.START"
        const val ACTION_STOP = "dev.codearts.mobile.action.STOP"
        private const val CHANNEL_ID = "codearts_local_runtime"
        private const val NOTIFICATION_ID = 4109
        private const val API_CONTRACT_EXPORT_WAIT_MILLIS = 40_000L
        private const val API_CONTRACT_EXPORT_POLL_MILLIS = 1_000L
    }
}

object RuntimeStatus {
    @Volatile var lastError: String? = null
    @Volatile var lastExitCode: Int? = null
    @Volatile var startedAtMillis: Long? = null
}
