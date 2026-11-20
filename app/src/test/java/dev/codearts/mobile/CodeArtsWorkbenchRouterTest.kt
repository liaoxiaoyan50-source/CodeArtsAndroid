package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeArtsWorkbenchRouterTest {
    @Test fun servesOnlyTheLocalWorkbenchShellAndItsStaticAssets() {
        assertEquals("workbench/index.html", route("/"))
        assertEquals("workbench/index.html", route("/index.html"))
        assertEquals("workbench/workbench.css", route("/workbench.css"))
        assertEquals("workbench/workbench.js", route("/workbench.js"))
    }

    @Test fun leavesAllRealCodeArtsApiAndEventRequestsUntouched() {
        assertNull(route("/session"))
        assertNull(route("/session/ses_123/message"))
        assertNull(route("/event"))
        assertNull(route("/provider"))
        assertNull(route("/cag/model"))
        assertNull(route("/file"))
        assertNull(route("/pty"))
    }

    @Test fun rejectsNonGetRequestsAndNonLoopbackOrigins() {
        assertNull(CodeArtsWorkbenchRouter.resolve("POST", "http", "127.0.0.1", 4096, "/"))
        assertNull(CodeArtsWorkbenchRouter.resolve("GET", "https", "127.0.0.1", 4096, "/"))
        assertNull(CodeArtsWorkbenchRouter.resolve("GET", "http", "192.168.1.2", 4096, "/"))
        assertNull(CodeArtsWorkbenchRouter.resolve("GET", "http", "127.0.0.1", 4097, "/"))
    }

    private fun route(path: String): String? =
        CodeArtsWorkbenchRouter.resolve("GET", "http", "127.0.0.1", 4096, path)
}
