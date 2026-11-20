package dev.codearts.mobile

import android.content.Context
import java.io.File

object RuntimeLayout {
    data class Paths(
        val runtimeDir: File,
        val proot: File,
        val prootLoader: File,
        val rootfs: File,
        val workspace: File,
        val launcher: File,
        val attachLauncher: File,
        val bootstrapLauncher: File,
        val bootstrapScript: File,
        val log: File,
        val installLog: File,
        val prootTmp: File,
    )

    fun from(context: Context): Paths {
        val runtime = File(context.filesDir, "runtime")
        return Paths(
            runtimeDir = runtime,
            proot = File(runtime, "bin/proot"),
            prootLoader = ProotLoaderPath.inNativeLibraryDir(context.applicationInfo.nativeLibraryDir),
            rootfs = File(runtime, "rootfs"),
            workspace = File(context.filesDir, "workspaces/default"),
            launcher = File(runtime, "start-codearts.sh"),
            attachLauncher = File(runtime, "attach-codearts-tui.sh"),
            bootstrapLauncher = File(runtime, "bootstrap-codearts-runtime.sh"),
            bootstrapScript = File(runtime, "bootstrap-codearts.sh"),
            log = File(context.filesDir, "logs/codearts-serve.log"),
            installLog = File(context.filesDir, "logs/runtime-install.log"),
            prootTmp = File(context.cacheDir, "proot-tmp"),
        )
    }

    fun ensureDirectories(context: Context): Paths {
        val paths = from(context)
        listOf(
            paths.runtimeDir,
            paths.rootfs,
            paths.workspace,
            paths.log.parentFile!!,
            paths.installLog.parentFile!!,
            paths.prootTmp,
        ).forEach { it.mkdirs() }

        copyAssetIfChanged(context, "runtime/start-codearts.sh", paths.launcher)
        copyAssetIfChanged(context, "runtime/attach-codearts-tui.sh", paths.attachLauncher)
        copyAssetIfChanged(context, "runtime/bootstrap-codearts-runtime.sh", paths.bootstrapLauncher)
        copyAssetIfChanged(context, "runtime/bootstrap-codearts.sh", paths.bootstrapScript)
        return paths
    }

    private fun copyAssetIfChanged(context: Context, assetPath: String, destination: File) {
        val assetText = context.assets.open(assetPath).bufferedReader().use { it.readText() }
        if (destination.isFile && destination.readText() == assetText) return
        destination.parentFile?.mkdirs()
        destination.writeText(assetText)
        check(destination.setReadable(true, true)) { "无法设置运行脚本读取权限：${destination.name}" }
        check(destination.setWritable(true, true)) { "无法设置运行脚本写入权限：${destination.name}" }
        check(destination.setExecutable(true, true)) { "无法设置运行脚本执行权限：${destination.name}" }
    }

    fun missingRequirements(paths: Paths): List<String> = buildList {
        if (!paths.proot.isFile || !paths.proot.canExecute()) {
            add("PRoot Android ARM64 主程序：${paths.proot.path}")
        }
        if (!paths.prootLoader.isFile || !paths.prootLoader.canExecute()) {
            add("APK 原生 PRoot guest loader 缺失：${paths.prootLoader.path}（需要重新构建并安装 APK）")
        }
        if (!File(paths.rootfs, "etc/os-release").isFile) {
            add("Ubuntu 24.04 ARM64 rootfs：${paths.rootfs.path}")
        }
        val cli = File(paths.rootfs, "root/.codeartsdoer/installers/codearts")
        if (!cli.isFile || !cli.canExecute()) {
            add("官方 CodeArts CLI：${cli.path}")
        }
    }
}
