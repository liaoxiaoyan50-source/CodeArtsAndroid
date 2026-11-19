package dev.codearts.mobile

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsWorkspaceTrustSettingsTest {
    @Test fun missingSettingsRequireExplicitTrustConfirmation() {
        val root = Files.createTempDirectory("codearts-settings-missing").toFile()
        try {
            assertTrue(
                CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(File(root, "settings.json")),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun enabledTrueRequiresTrustConfirmation() {
        val root = Files.createTempDirectory("codearts-settings-enabled").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":true,"other":"keep"}""")
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun explicitlyDisabledRestrictedModeAllowsStartup() {
        val root = Files.createTempDirectory("codearts-settings-disabled").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":false}""")
            assertFalse(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun settingsWithoutEnabledFieldRequireExplicitConfirmation() {
        val root = Files.createTempDirectory("codearts-settings-no-enabled").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"theme":"dark"}""")
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun changingRestrictedModePreservesUnrelatedSettings() {
        val root = Files.createTempDirectory("codearts-settings-preserve").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":true,"theme":"dark","nested":{"keep":1}}""")

            CodeArtsWorkspaceTrustSettings.setRestrictedModeEnabled(settings, false)

            val json = JSONObject(settings.readText())
            assertFalse(json.getBoolean("enabled"))
            assertEquals("dark", json.getString("theme"))
            assertEquals(1, json.getJSONObject("nested").getInt("keep"))
            assertFalse(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun explicitTrustCreatesSettingsFileAndCanBeReversed() {
        val root = Files.createTempDirectory("codearts-settings-create").toFile()
        try {
            val settings = File(root, "cli-data/settings.json")
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings))

            CodeArtsWorkspaceTrustSettings.setRestrictedModeEnabled(settings, false)
            assertTrue(settings.isFile)
            assertFalse(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings))

            CodeArtsWorkspaceTrustSettings.setRestrictedModeEnabled(settings, true)
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings))
        } finally {
            root.deleteRecursively()
        }
    }
}
