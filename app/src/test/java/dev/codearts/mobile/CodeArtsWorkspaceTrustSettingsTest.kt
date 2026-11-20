package dev.codearts.mobile

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsWorkspaceTrustSettingsTest {
    @Test fun missingSettingsRequireExplicitWorkspaceTrustConfirmation() {
        val root = Files.createTempDirectory("codearts-settings-missing").toFile()
        try {
            assertTrue(
                CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(
                    File(root, "settings.json"),
                    "/workspace",
                ),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun legacyRestrictedModeTrueRequiresConfirmation() {
        val root = Files.createTempDirectory("codearts-legacy-restricted").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":true,"security":{"folderTrust":{"enabled":true},"trustedFolders":["/workspace"]}}""")
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/workspace"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun legacyRestrictedModeFalseDoesNotTrustAnUnlistedWorkspace() {
        val root = Files.createTempDirectory("codearts-not-listed").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":false,"security":{"folderTrust":{"enabled":true},"trustedFolders":[]}}""")
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/workspace"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun explicitTrustedFoldersEntryAllowsWorkspaceWhileFolderTrustRemainsEnabled() {
        val root = Files.createTempDirectory("codearts-listed").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":false,"security":{"folderTrust":{"enabled":true},"trustedFolders":["/workspace"]}}""")
            assertFalse(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/workspace"))
            assertTrue(CodeArtsWorkspaceTrustSettings.isFolderTrustEnabled(settings))
            assertTrue(CodeArtsWorkspaceTrustSettings.isWorkspaceTrusted(settings, "/workspace"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun trustedParentDirectoryCoversWorkspaceSubdirectory() {
        val root = Files.createTempDirectory("codearts-parent-trusted").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":false,"security":{"folderTrust":{"enabled":true},"trustedFolders":["/"]}}""")
            assertFalse(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/workspace"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun missingFolderTrustEnabledDefaultsToEnabledAndRequiresPathTrust() {
        val root = Files.createTempDirectory("codearts-folder-trust-default").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":false,"security":{"trustedFolders":[]}}""")
            assertTrue(CodeArtsWorkspaceTrustSettings.isFolderTrustEnabled(settings))
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/workspace"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun explicitFolderTrustDisabledIsPreservedAndDoesNotRequirePathEntry() {
        val root = Files.createTempDirectory("codearts-folder-trust-off").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText("""{"enabled":false,"security":{"folderTrust":{"enabled":false},"trustedFolders":[]}}""")
            assertFalse(CodeArtsWorkspaceTrustSettings.isFolderTrustEnabled(settings))
            assertFalse(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/workspace"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun trustWorkspaceAddsOnlyWorkspaceAndPreservesFolderTrustPolicy() {
        val root = Files.createTempDirectory("codearts-trust-merge").toFile()
        try {
            val settings = File(root, "settings.json")
            settings.writeText(
                """{"enabled":true,"theme":"dark","security":{"folderTrust":{"enabled":true,"other":7},"trustedFolders":["/projects"],"other":"keep"},"unrelated":{"keep":1}}""",
            )

            CodeArtsWorkspaceTrustSettings.trustWorkspace(settings, "/workspace")

            val json = JSONObject(settings.readText())
            val security = json.getJSONObject("security")
            val folderTrust = security.getJSONObject("folderTrust")
            val folders = security.getJSONArray("trustedFolders")

            assertFalse(json.getBoolean("enabled"))
            assertEquals("dark", json.getString("theme"))
            assertEquals(1, json.getJSONObject("unrelated").getInt("keep"))
            assertTrue(folderTrust.getBoolean("enabled"))
            assertEquals(7, folderTrust.getInt("other"))
            assertEquals("keep", security.getString("other"))
            assertEquals(2, folders.length())
            assertEquals("/projects", folders.getString(0))
            assertEquals("/workspace", folders.getString(1))
            assertFalse(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/workspace"))
            assertTrue(CodeArtsWorkspaceTrustSettings.requiresTrustConfirmation(settings, "/another-folder"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun trustingSameWorkspaceIsIdempotent() {
        val root = Files.createTempDirectory("codearts-trust-idempotent").toFile()
        try {
            val settings = File(root, "settings.json")
            CodeArtsWorkspaceTrustSettings.trustWorkspace(settings, "/workspace")
            CodeArtsWorkspaceTrustSettings.trustWorkspace(settings, "/workspace")

            val json = JSONObject(settings.readText())
            val folders = json.getJSONObject("security").getJSONArray("trustedFolders")
            assertEquals(1, folders.length())
            assertEquals("/workspace", folders.getString(0))
        } finally {
            root.deleteRecursively()
        }
    }
}
