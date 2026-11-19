package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class CredentialLogRedactorTest {
    @Test fun redactsAkSkAndLoopbackCredentialsFromOutput() {
        val source = "AK=ak-secret SK=sk-secret user=local pass=local-pass"
        val redacted = CredentialLogRedactor.redact(source, listOf("ak-secret", "sk-secret", "local", "local-pass"))
        assertEquals("AK=<redacted> SK=<redacted> user=<redacted> pass=<redacted>", redacted)
    }

    @Test fun leavesOrdinaryLogLinesUnchanged() {
        assertEquals("Database migration complete.", CredentialLogRedactor.redact("Database migration complete.", emptyList()))
    }
}
