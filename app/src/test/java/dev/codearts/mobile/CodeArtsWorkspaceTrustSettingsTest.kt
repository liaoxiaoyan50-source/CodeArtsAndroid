package dev.codearts.mobile

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsWorkspaceTrustSettingsTest {
    @Test fun missingSettingsUseOfficialDefaultRestrictedModeDisabled() {
        val root = Files.createTempDirectory("codearts-settings-default").toFile()
        try {
            val settings = File(root, "settings.json")
            assertFalse(CodeArtsWorkspaceTrustSettings.isRestrictedModeEnabled(settings))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun detectsRestrictedModeEnabled() {
        val root = Files.createTempDirectory("codearts-settings-enabled").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":true,"other":"keep"}""")
            assertTrue(CodeArtsWorkspaceTrustSettings.isRestrictedModeEnabled(settings))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun changingRestrictedModePreservesUnrelatedSettings() {
        val root = Files.createTempDirectory("codearts-settings-preserve").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.parentFile?.mkdirs()
            settings.writeText("""{"enabled":true,"theme":"dark","nested":{"keep":1}}""")

            CodeArtsWorkspaceTrustSettings.setRestrictedModeEnabled(settings, false)

            val json = JSONObject(settings.readText())
            assertFalse(json.getBoolean("enabled"))
            assertEquals("dark", json.getString("theme"))
            assertEquals(1, json.getJSONObject("nested").getInt("keep"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun canRestoreRestrictedModeAfterTrustWasGranted() {
        val root = Files.createTempDirectory("codearts-settings-restore").toFile()
        try {
            val settings = File(root, "settings.json")
            CodeArtsWorkspaceTrustSettings.setRestrictedModeEnabled(settings, false)
            CodeArtsWorkspaceTrustSettings.setRestrictedModeEnabled(settings, true)

            assertTrue(CodeArtsWorkspaceTrustSettings.isRestrictedModeEnabled(settings))
        } finally {
            root.deleteRecursively()
        }
    }
}
