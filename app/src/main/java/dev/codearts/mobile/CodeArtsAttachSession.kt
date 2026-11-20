package dev.codearts.mobile

import android.content.Context
import java.io.InputStreamReader
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the official `codearts attach` client in a Linux pseudo-terminal inside PRoot.
 * The long-lived `codearts serve` process remains owned by CodeArtsRuntimeService.
 */
internal class CodeArtsAttachSession(
    private val context: Context,
    private val onOutput: (String) -> Unit,
    private val onExit: (Int) -> Unit,
) {
    private val outputLock = Any()
    private val closed = AtomicBoolean(false)

    @Volatile
    private var process: Process? = null

    fun start() {
        check(process?.isAlive != true) { "CodeArts TUI is already running." }
        val username = checkNotNull(ServerSession.username) {
            "Local CodeArts server username is unavailable. Restart the local service."
        }
        val password = checkNotNull(ServerSession.password) {
            "Local CodeArts server password is unavailable. Restart the local service."
        }
        val cliCredentials = checkNotNull(CodeArtsCredentialVault.load(context)) {
            "CodeArts CLI AK/SK are not available in encrypted storage. Reconfigure credentials in the app."
        }
        val paths = RuntimeLayout.ensureDirectories(context)
        val missing = RuntimeLayout.missingRequirements(paths)
        check(missing.isEmpty()) { "Local CodeArts runtime is incomplete: ${missing.joinToString("; ")}" }
        check(paths.attachLauncher.isFile && paths.attachLauncher.canExecute()) {
            "CodeArts attach launcher is missing: ${paths.attachLauncher.path}"
        }

        closed.set(false)
        val cliPath = "/root/.codeartsdoer/installers/codearts"
        val builder = ProcessBuilder("/system/bin/sh", paths.attachLauncher.absolutePath)
            .redirectErrorStream(true)
        builder.environment().apply {
            put("PROOT_BIN", paths.proot.absolutePath)
            put("PROOT_LOADER", paths.prootLoader.absolutePath)
            put("ROOTFS_DIR", paths.rootfs.absolutePath)
            put("WORKSPACE_DIR", paths.workspace.absolutePath)
            put("PROOT_TMP_DIR", paths.prootTmp.absolutePath)
            put("CODEARTS_SERVER_USERNAME", username)
            put("CODEARTS_SERVER_PASSWORD", password)
            put("CODEARTS_ATTACH_COMMAND", CodeArtsAttachCommand.build(cliPath))
            // The attach client is a separate CodeArts CLI process. It needs the
            // same AK/SK as the server process; those variables are not inherited
            // from codearts serve across independent ProcessBuilder instances.
            CodeArtsAttachEnvironment.addCredentials(this, cliCredentials)
        }

        val child = builder.start()
        process = child
        Thread({
            try {
                InputStreamReader(child.inputStream, StandardCharsets.UTF_8).use { reader ->
                    val buffer = CharArray(2048)
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        if (count > 0 && !closed.get()) onOutput(String(buffer, 0, count))
                    }
                }
            } catch (error: Exception) {
                if (!closed.get()) onOutput("\r\n[CodeArts TUI output error] ${error.message}\r\n")
            }
        }, "codearts-attach-output").apply {
            isDaemon = true
            start()
        }
        Thread({
            val exitCode = runCatching { child.waitFor() }.getOrDefault(-1)
            if (process === child) process = null
            if (!closed.get()) onExit(exitCode)
        }, "codearts-attach-watcher").apply {
            isDaemon = true
            start()
        }
    }

    fun sendInput(value: String) {
        val child = process ?: return
        if (!child.isAlive || value.isEmpty()) return
        synchronized(outputLock) {
            runCatching {
                val output: OutputStream = child.outputStream
                output.write(value.toByteArray(StandardCharsets.UTF_8))
                output.flush()
            }.onFailure { error ->
                if (!closed.get()) onOutput("\r\n[CodeArts TUI input error] ${error.message}\r\n")
            }
        }
    }

    fun stop() {
        if (!closed.compareAndSet(false, true)) return
        val child = process ?: return
        synchronized(outputLock) {
            runCatching {
                child.outputStream.write(byteArrayOf(3))
                child.outputStream.flush()
            }
        }
        Thread({
            val exited = runCatching { child.waitFor(700, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!exited) {
                child.destroy()
                val stopped = runCatching { child.waitFor(250, TimeUnit.MILLISECONDS) }.getOrDefault(false)
                if (!stopped && child.isAlive) child.destroyForcibly()
            }
            if (process === child) process = null
        }, "codearts-attach-stop").apply {
            isDaemon = true
            start()
        }
    }

    val isRunning: Boolean
        get() = process?.isAlive == true
}
