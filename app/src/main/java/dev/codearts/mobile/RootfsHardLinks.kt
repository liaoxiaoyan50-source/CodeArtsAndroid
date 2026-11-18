package dev.codearts.mobile

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Android app-private filesystems do not consistently support creating POSIX hard links.
 * OCI rootfs tar hard links are therefore materialized as regular file copies.
 */
internal object RootfsHardLinks {
    fun materialize(root: File, pendingLinks: List<Pair<File, String>>) {
        val base = root.canonicalFile
        val remaining = pendingLinks.toMutableList()

        while (remaining.isNotEmpty()) {
            var resolvedAny = false
            val iterator = remaining.iterator()
            while (iterator.hasNext()) {
                val (link, targetName) = iterator.next()
                val target = safeTarget(base, targetName)
                if (!target.isFile) continue

                link.parentFile?.mkdirs()
                Files.copy(
                    target.toPath(),
                    link.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                check(link.setReadable(target.canRead(), false)) {
                    "无法设置 rootfs hardlink 副本读取权限：${link.path}"
                }
                check(link.setWritable(target.canWrite(), false)) {
                    "无法设置 rootfs hardlink 副本写入权限：${link.path}"
                }
                check(link.setExecutable(target.canExecute(), false)) {
                    "无法设置 rootfs hardlink 副本执行权限：${link.path}"
                }
                iterator.remove()
                resolvedAny = true
            }

            require(resolvedAny || remaining.isEmpty()) {
                "Ubuntu rootfs 包含无法解析的硬链接目标：" +
                    remaining.joinToString { "${it.first.path} -> ${it.second}" }
            }
        }
    }

    private fun safeTarget(root: File, entryName: String): File {
        require(entryName.isNotBlank() && !entryName.startsWith("/") && !entryName.contains('\u0000')) {
            "Ubuntu rootfs 包含非法硬链接目标：$entryName"
        }
        val target = File(root, entryName).canonicalFile
        require(target.toPath().startsWith(root.toPath())) {
            "Ubuntu rootfs 硬链接目标越界：$entryName"
        }
        return target
    }
}
