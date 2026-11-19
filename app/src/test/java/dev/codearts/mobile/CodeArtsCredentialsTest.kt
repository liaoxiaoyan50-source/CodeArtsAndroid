package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class CodeArtsCredentialsTest {
    @Test fun trimsAccessKeyButPreservesSecretKey() {
        val credentials = CodeArtsCredentials.create("  AK-value  ", "  SK-value  ")

        assertNotNull(credentials)
        val actual = requireNotNull(credentials)
        assertEquals("AK-value", actual.accessKey)
        assertEquals("  SK-value  ", actual.secretKey)
    }

    @Test fun rejectsBlankKeys() {
        assertNull(CodeArtsCredentials.create(" ", "SK-value"))
        assertNull(CodeArtsCredentials.create("AK-value", "  "))
    }

    @Test fun mapsKeysToExpectedCliEnvironmentNames() {
        val env = CodeArtsCredentials("AK-value", "SK-value").toEnvironment()
        assertEquals("AK-value", env["CODEARTS_CLI_AK"])
        assertEquals("SK-value", env["CODEARTS_CLI_SK"])
    }
}
