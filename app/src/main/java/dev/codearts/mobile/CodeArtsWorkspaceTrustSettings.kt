package dev.codearts.mobile

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.json.JSONObject

/**
 * CodeArts documents settings.json's "enabled" flag as its restricted-use/workspace-trust
 * mode. A missing file is treated as unconfigured because the headless server cannot answer
 * the interactive trust prompt. Changing the flag requires an explicit user trust decision.
 */
internal object CodeArtsWorkspaceTrustSettings {
    fun settingsFile(rootfs: File): File =
        File(rootfs, "root/.codeartsdoer/cli-data/settings.json")

    fun isRestrictedModeEnabled(settingsFile: File): Boolean {
        require(settingsFile.isFile && settingsFile.canRead()) {
            "CodeArts CLI 设置文件不存在或不可读：${settingsFile.path}"
        }
        val json = JSONObject(settingsFile.readText(Charsets.UTF_8))
        require(json.has("enabled")) {
            "CodeArts CLI settings.json 缺少 enabled 字段：${settingsFile.path}"
        }
        return json.optBoolean("enabled", true)
    }

    /**
     * Headless serve cannot display the CLI's interactive trust prompt. Treat an absent
     * file or absent enabled field as unconfigured, not as an implicit trust decision.
     */
    fun requiresTrustConfirmation(settingsFile: File): Boolean {
        if (!settingsFile.exists()) return true
        return isRestrictedModeEnabled(settingsFile)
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
            check(settingsFile.isFile && !isRestrictedModeEnabled(settingsFile)) {
                "CodeArts CLI 受限模式设置写入后校验失败：${settingsFile.path}"
            }
        } finally {
            temporary.delete()
        }
    }
}
