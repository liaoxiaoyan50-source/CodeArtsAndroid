package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsAttachCommandTest {
    @Test fun launchesTheOfficialAttachTuiAgainstThePhoneLocalServer() {
        val command = CodeArtsAttachCommand.build("/root/.codeartsdoer/installers/codearts")

        assertTrue(command.contains(" attach ${CodeArtsAttachCommand.SERVER_URL}"))
        assertTrue(command.contains("http://127.0.0.1:4096"))
        assertTrue(command.contains("--dir /workspace"))
    }

    @Test fun allocatesAFixedInteractivePseudoTerminalForTheMobileViewport() {
        val command = CodeArtsAttachCommand.build("/usr/local/bin/codearts")

        assertTrue(command.contains("stty rows ${CodeArtsAttachCommand.DEFAULT_ROWS}"))
        assertTrue(command.contains("cols ${CodeArtsAttachCommand.DEFAULT_COLUMNS}"))
        assertTrue(command.startsWith("stty "))
    }

    @Test fun shellQuotesCliPathsInsteadOfTreatingThemAsShellSyntax() {
        val command = CodeArtsAttachCommand.build("/tmp/codearts cli")

        assertTrue(command.contains("'/tmp/codearts cli'"))
    }

    @Test fun usesOnlyTheLoopbackServerAndWorkspaceDirectory() {
        assertEquals("http://127.0.0.1:4096", CodeArtsAttachCommand.SERVER_URL)
        assertEquals("/workspace", CodeArtsAttachCommand.WORKSPACE_PATH)
    }
}
