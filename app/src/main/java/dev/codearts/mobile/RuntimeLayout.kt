package dev.codearts.mobile

import android.content.Context
import java.io.File

object RuntimeLayout {
    data class Paths(
        val runtimeDir: File,
        val proot: File,
        val rootfs: File,
        val workspace: File,
        val launcher: File,
        val log: File,
        val prootTmp: File,
    )

    fun from(context: Context): Paths {
        val runtime = File(context.filesDir, "runtime")
        return Paths(
            runtimeDir = runtime,
            proot = File(context.applicationInfo.nativeLibraryDir, "libproot.so"),
            rootfs = File(runtime, "rootfs"),
            workspace = File(context.filesDir, "workspaces/default"),
            launcher = File(runtime, "start-codearts.sh"),
            log = File(context.filesDir, "logs/codearts-serve.log"),
            prootTmp = File(context.cacheDir, "proot-tmp"),
        )
    }

    fun ensureDirectories(context: Context): Paths {
        val p = from(context)
        listOf(p.runtimeDir, p.rootfs, p.workspace, p.log.parentFile!!, p.prootTmp).forEach { it.mkdirs() }
        val asset = context.assets.open("runtime/start-codearts.sh").bufferedReader().use { it.readText() }
        if (!p.launcher.isFile || p.launcher.readText() != asset) {
            p.launcher.parentFile?.mkdirs()
            p.launcher.writeText(asset)
            p.launcher.setReadable(true, true)
            p.launcher.setWritable(true, true)
            p.launcher.setExecutable(true, true)
        }
        return p
    }

    fun missingRequirements(p: Paths): List<String> = buildList {
        if (!p.proot.isFile || !p.proot.canExecute()) add("PRoot Android ARM64：${p.proot.path}")
        if (!File(p.rootfs, "etc/os-release").isFile) add("Debian 12 / Ubuntu 24.04 ARM64 rootfs：${p.rootfs.path}")
        val cli = File(p.rootfs, "root/.codeartsdoer/installers/codearts")
        if (!cli.isFile || !cli.canExecute()) add("官方 CodeArts CLI：${cli.path}")
    }
}
