package dev.codearts.mobile

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.json.JSONObject

/**
 * CodeArts documents settings.json's "enabled" flag as its restricted-use/workspace-trust
 * mode. A missing file defaults to false. Changing it is an explicit user trust decision.
 */
internal object CodeArtsWorkspaceTrustSettings {
    fun settingsFile(rootfs: File): File =
        File(rootfs, "root/.codeartsdoer/cli-data/settings.json")

    fun isRestrictedModeEnabled(settingsFile: File): Boolean {
        if (!settingsFile.exists()) return false
        require(settingsFile.isFile && settingsFile.canRead()) {
            "无法读取 CodeArts CLI 设置文件：${settingsFile.path}"
        }
        val json = JSONObject(settingsFile.readText(Charsets.UTF_8))
        return json.optBoolean("enabled", false)
    }

    fun setRestrictedModeEnabled(settingsFile: File, enabled: Boolean) {
        val parent = settingsFile.parentFile
            ?: throw IllegalArgumentException("CodeArts settings.json has no parent directory")
        check(parent.exists() || parent.mkdirs()) {
            "无法创建 CodeArts CLI 设置目录：${parent.path}"
        }

        val json = if (settingsFile.isFile) {
            JSONObject(settingsFile.readText(Charsets.UTF_8))
        } else {
            JSONObject()
        }
        json.put("enabled", enabled)

        val temporary = File(parent, settingsFile.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(json.toString(2).toByteArray(Charsets.UTF_8))
                output.write('\n'.code)
                output.fd.sync()
            }
            temporary.setReadable(false, false)
            check(temporary.setReadable(true, true)) { "无法设置 CodeArts 设置文件读取权限" }
            temporary.setWritable(false, false)
            check(temporary.setWritable(true, true)) { "无法设置 CodeArts 设置文件写入权限" }

            try {
                Files.move(
                    temporary.toPath(),
                    settingsFile.toPath(),
                    ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                Files.move(
                    temporary.toPath(),
                    settingsFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            temporary.delete()
        }
    }
}
