package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class CodeArtsAttachEnvironmentTest {
    @Test fun forwardsTheStoredCodeArtsAkAndSkToTheAttachClientProcess() {
        val credentials = requireNotNull(CodeArtsCredentials.create("AK-test", "SK-test"))
        val environment = mutableMapOf<String, String>()

        CodeArtsAttachEnvironment.addCredentials(environment, credentials)

        assertEquals("AK-test", environment["CODEARTS_CLI_AK"])
        assertEquals("SK-test", environment["CODEARTS_CLI_SK"])
    }

    @Test fun preservesExistingAttachEnvironmentEntries() {
        val credentials = requireNotNull(CodeArtsCredentials.create("AK-test", "SK-test"))
        val environment = mutableMapOf("CODEARTS_SERVER_USERNAME" to "mobile-test")

        CodeArtsAttachEnvironment.addCredentials(environment, credentials)

        assertEquals("mobile-test", environment["CODEARTS_SERVER_USERNAME"])
        assertEquals("AK-test", environment["CODEARTS_CLI_AK"])
        assertEquals("SK-test", environment["CODEARTS_CLI_SK"])
    }
}
