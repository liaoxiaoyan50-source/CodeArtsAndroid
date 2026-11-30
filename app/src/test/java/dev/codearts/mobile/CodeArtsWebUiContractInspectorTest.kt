package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsWebUiContractInspectorTest {
    @Test fun extractsOnlySameOriginJavaScriptEntryPointsAndModulePreloads() {
        val html = """
            <!doctype html>
            <html>
              <head>
                <link rel="modulepreload" href="/assets/vendor.js">
                <script type="module" src="/assets/main.js"></script>
                <script src="./assets/legacy.js"></script>
                <script src="https://cdn.example.invalid/remote.js"></script>
                <script src="data:text/javascript,alert(1)"></script>
              </head>
            </html>
        """.trimIndent()

        val paths = CodeArtsWebUiContractInspector.extractScriptPaths(
            html,
            "http://127.0.0.1:4097/",
        )

        assertEquals(
            listOf("/assets/legacy.js", "/assets/main.js", "/assets/vendor.js"),
            paths,
        )
    }

    @Test fun onlyClassifiesKnownApiRouteStringLiterals() {
        val html = """<script src="/assets/app.js"></script>"""
        val report = CodeArtsWebUiContractInspector.inspectSources(
            pageUrl = "http://127.0.0.1:4097/",
            html = html,
            javascriptSources = mapOf(
                "/assets/app.js" to """
                    fetch("/session");
                    new EventSource("/event");
                    fetch("/api/session");
                    fetch("/api/event");
                    const help = "The session endpoint is available";
                    const css = "/assets/app.css";
                """.trimIndent(),
            ),
        )

        assertEquals(
            listOf("/api/event", "/api/session", "/event", "/session"),
            report.apiPaths,
        )
        assertEquals(CodeArtsWebUiContractInspector.Protocol.MIXED, report.protocol)
        assertTrue(report.scriptPaths.contains("/assets/app.js"))
    }

    @Test fun identifiesTheCurrentV1StyleWebClientWithoutAssumingV2() {
        val report = CodeArtsWebUiContractInspector.inspectSources(
            pageUrl = "http://127.0.0.1:4097/",
            html = """<script src="/assets/app.js"></script>""",
            javascriptSources = mapOf(
                "/assets/app.js" to """fetch("/session"); new EventSource("/event");""",
            ),
        )

        assertEquals(CodeArtsWebUiContractInspector.Protocol.V1, report.protocol)
        assertTrue(report.apiPaths.contains("/session"))
        assertFalse(report.apiPaths.any { it.startsWith("/api/") })
    }

    @Test fun reportsUnknownWhenNoRecognizedApiRoutesAreFound() {
        val report = CodeArtsWebUiContractInspector.inspectSources(
            pageUrl = "http://127.0.0.1:4097/",
            html = """<script src="/assets/app.js"></script>""",
            javascriptSources = mapOf("/assets/app.js" to """fetch("/health");"""),
        )

        assertEquals(CodeArtsWebUiContractInspector.Protocol.UNKNOWN, report.protocol)
        assertTrue(report.apiPaths.isEmpty())
    }

    @Test fun inventoryReportContainsRoutesButNeverJavascriptSource() {
        val report = CodeArtsWebUiContractInspector.inspectSources(
            pageUrl = "http://127.0.0.1:4097/",
            html = """<script src="/assets/app.js"></script>""",
            javascriptSources = mapOf(
                "/assets/app.js" to """fetch("/api/session"); const privateText = "do not export";""",
            ),
        )

        val formatted = CodeArtsWebUiContractInspector.formatReport(report)

        assertTrue(formatted.contains("Observed protocol hints in root-declared JavaScript: V2"))
        assertTrue(formatted.contains("API: /api/session"))
        assertTrue(formatted.contains("dynamically imported JavaScript chunks may not be included"))
        assertFalse(formatted.contains("do not export"))
        assertFalse(formatted.contains("fetch("))
    }

    @Test fun ignoresApiLikeStringsThatAreNotRouteLiterals() {
        val report = CodeArtsWebUiContractInspector.inspectSources(
            pageUrl = "http://127.0.0.1:4097/",
            html = """<script src="/assets/app.js"></script>""",
            javascriptSources = mapOf(
                "/assets/app.js" to """
                    const label = "Use /api/session to call the API";
                    const description = "session management";
                    const path = "/assets/session-icon.svg";
                """.trimIndent(),
            ),
        )

        assertTrue(report.apiPaths.isEmpty())
    }
}
