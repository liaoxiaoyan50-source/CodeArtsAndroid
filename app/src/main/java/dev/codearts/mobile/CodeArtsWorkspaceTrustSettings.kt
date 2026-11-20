package dev.codearts.mobile

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.json.JSONArray
import org.json.JSONObject

/**
 * CodeArts CLI has two independent settings:
 * - top-level "enabled": legacy restricted-use mode documented by Huawei.
 * - security.folderTrust.enabled + security.trustedFolders: the newer per-folder trust gate
 *   used by the CLI's headless serve/kernel process.
 *
 * For this app we keep the per-folder trust gate enabled and trust only the guest path
 * /workspace. This prevents the headless server from waiting for an interactive TTY prompt.
 */
internal object CodeArtsWorkspaceTrustSettings {
    const val GUEST_WORKSPACE_PATH = "/workspace"

    fun settingsFile(rootfs: File): File =
        File(rootfs, "root/.codeartsdoer/cli-data/settings.json")

    private fun readSettings(settingsFile: File): JSONObject {
        require(settingsFile.isFile && settingsFile.canRead()) {
            "CodeArts CLI 设置文件不存在或不可读：${settingsFile.path}"
        }
        return JSONObject(settingsFile.readText(Charsets.UTF_8))
    }

    fun isRestrictedModeEnabled(settingsFile: File): Boolean =
        readSettings(settingsFile).optBoolean("enabled", false)

    fun isFolderTrustEnabled(settingsFile: File): Boolean {
        val security = readSettings(settingsFile).optJSONObject("security") ?: return true
        val folderTrust = security.optJSONObject("folderTrust") ?: return true
        return folderTrust.optBoolean("enabled", true)
    }

    fun trustedFolders(settingsFile: File): List<String> {
        val security = readSettings(settingsFile).optJSONObject("security") ?: return emptyList()
        val folders = security.optJSONArray("trustedFolders") ?: return emptyList()
        return buildList {
            for (index in 0 until folders.length()) {
                val path = folders.optString(index, "")
                if (path.isNotBlank()) add(path)
            }
        }
    }

    private fun normalizeGuestPath(path: String): String {
        require(path.startsWith("/") && path.isNotBlank()) {
            "CodeArts guest workspace path must be absolute: $path"
        }
        val normalized = path.split('/').filter { it.isNotEmpty() && it != "." }
        require(normalized.none { it == ".." }) {
            "CodeArts guest workspace path must not contain '..': $path"
        }
        return if (normalized.isEmpty()) "/" else "/" + normalized.joinToString("/")
    }

    fun isWorkspaceTrusted(settingsFile: File, workspacePath: String): Boolean {
        if (!isFolderTrustEnabled(settingsFile)) return true
        val target = normalizeGuestPath(workspacePath)
        return trustedFolders(settingsFile).any { entry ->
            val trusted = runCatching { normalizeGuestPath(entry) }.getOrNull() ?: return@any false
            trusted == "/" || target == trusted || target.startsWith(trusted.trimEnd('/') + "/")
        }
    }

    /**
     * A missing settings file is not proof of trust. In headless serve mode there is no TTY
     * to answer the CLI's interactive folder-trust prompt.
     */
    fun requiresTrustConfirmation(
        settingsFile: File,
        workspacePath: String = GUEST_WORKSPACE_PATH,
    ): Boolean {
        if (!settingsFile.exists()) return true
        val settings = readSettings(settingsFile)
        if (settings.optBoolean("enabled", false)) return true
        return isFolderTrustEnabled(settingsFile) && !isWorkspaceTrusted(settingsFile, workspacePath)
    }

    /**
     * Explicitly trust the selected guest workspace without disabling the folder-trust gate.
     * Preserve existing settings, keep security.folderTrust.enabled as-is (defaulting to true),
     * merge the path idempotently, and turn off the legacy top-level restricted-use flag.
     */
    fun trustWorkspace(settingsFile: File, workspacePath: String = GUEST_WORKSPACE_PATH) {
        val workspace = normalizeGuestPath(workspacePath)
        val parent = settingsFile.parentFile
            ?: throw IllegalArgumentException("CodeArts settings.json has no parent directory")
        check(parent.exists() || parent.mkdirs()) {
            "无法创建 CodeArts CLI 设置目录：${parent.path}"
        }

        val settings = if (settingsFile.isFile) readSettings(settingsFile) else JSONObject()
        settings.put("enabled", false)

        val security = settings.optJSONObject("security") ?: JSONObject()
        val folderTrust = security.optJSONObject("folderTrust") ?: JSONObject()
        if (!folderTrust.has("enabled")) folderTrust.put("enabled", true)

        val existingFolders = security.optJSONArray("trustedFolders") ?: JSONArray()
        val mergedFolders = JSONArray()
        val seen = linkedSetOf<String>()
        for (index in 0 until existingFolders.length()) {
            val entry = existingFolders.optString(index, "")
            if (entry.isNotBlank() && seen.add(entry)) mergedFolders.put(entry)
        }
        if (seen.add(workspace)) mergedFolders.put(workspace)

        security.put("folderTrust", folderTrust)
        security.put("trustedFolders", mergedFolders)
        settings.put("security", security)

        val temporary = File(parent, settingsFile.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(settings.toString(2).toByteArray(Charsets.UTF_8))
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
                "CodeArts CLI 旧版受限模式设置写入后校验失败：${settingsFile.path}"
            }
            check(isWorkspaceTrusted(settingsFile, workspace)) {
                "CodeArts CLI trustedFolders 写入后仍未信任 $workspace：${settingsFile.path}"
            }
            check(isFolderTrustEnabled(settingsFile) == folderTrust.optBoolean("enabled", true)) {
                "CodeArts CLI folderTrust 设置写入后校验失败：${settingsFile.path}"
            }
        } finally {
            temporary.delete()
        }
    }
}
