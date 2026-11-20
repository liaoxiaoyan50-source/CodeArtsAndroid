package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsFrontendRouterTest {
    @Test fun interceptsOnlyTheLocalCodeArtsWorkbenchAndItsBundledAssets() {
        assertEquals(
            CodeArtsFrontendRoute.INDEX,
            CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/"),
        )
        assertEquals(
            CodeArtsFrontendRoute.STYLESHEET,
            CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/codearts.css"),
        )
        assertEquals(
            CodeArtsFrontendRoute.SCRIPT,
            CodeArtsFrontendRouter.resolve("GET", "http", "localhost", 4096, "/codearts.js"),
        )
        assertEquals(
            CodeArtsFrontendRoute.FAVICON,
            CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/favicon.ico"),
        )
        assertEquals(
            CodeArtsFrontendRoute.OPENAPI_DOCUMENT,
            CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/__codearts/openapi"),
        )
        assertEquals(
            CodeArtsFrontendRoute.OPENAPI_SUMMARY,
            CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/__codearts/openapi-summary"),
        )
        assertEquals(
            CodeArtsFrontendRoute.LOCAL_TERMINAL,
            CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/__codearts/terminal"),
        )
        assertEquals(
            CodeArtsFrontendRoute.XTERM_SCRIPT,
            CodeArtsFrontendRouter.resolve("GET", "http", "localhost", 4096, "/terminal/xterm.js"),
        )
        assertEquals(
            CodeArtsFrontendRoute.XTERM_STYLESHEET,
            CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/terminal/xterm.css"),
        )
    }

    @Test fun doesNotInterceptRealCodeArtsApiCallsOrNonLocalOrigins() {
        assertNull(CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/session"))
        assertNull(CodeArtsFrontendRouter.resolve("POST", "http", "127.0.0.1", 4096, "/session"))
        assertNull(CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4096, "/pty/shells"))
        assertNull(CodeArtsFrontendRouter.resolve("GET", "https", "127.0.0.1", 4096, "/"))
        assertNull(CodeArtsFrontendRouter.resolve("GET", "http", "192.168.1.10", 4096, "/"))
        assertNull(CodeArtsFrontendRouter.resolve("GET", "http", "127.0.0.1", 4097, "/"))
        assertNull(CodeArtsFrontendRouter.resolve("POST", "http", "127.0.0.1", 4096, "/"))
    }
}

class CodeArtsOpenApiSummaryTest {
    @Test fun extractsOperationsAndTagsFromGeneratedOpenApiDocument() {
        val document = """
            {
              "openapi": "3.1.0",
              "info": {"title": "CodeArts Agent API", "version": "26.11.11"},
              "paths": {
                "/session": {
                  "get": {"operationId": "session.list", "summary": "List sessions", "tags": ["Session"]},
                  "post": {"operationId": "session.create", "summary": "Create session", "tags": ["Session"]}
                },
                "/provider": {
                  "get": {"operationId": "provider.list", "summary": "List providers", "tags": ["Provider"]}
                }
              }
            }
        """.trimIndent()

        val summary = CodeArtsOpenApiSummary.parse(document)

        assertEquals("3.1.0", summary?.openApiVersion)
        assertEquals("CodeArts Agent API", summary?.title)
        assertEquals("26.11.11", summary?.version)
        assertEquals(3, summary?.operationCount)
        assertEquals(listOf("Provider", "Session"), summary?.tags)
        assertEquals(listOf("GET /provider", "GET /session", "POST /session"), summary?.operations?.map { it.label }?.sorted())
    }

    @Test fun rejectsTextThatDoesNotContainAnOpenApiPathsObject() {
        assertNull(CodeArtsOpenApiSummary.parse("OpenAPI generation failed"))
        assertNull(CodeArtsOpenApiSummary.parse("""{"info":{"title":"not an API"},"components":{}}"""))
    }

    @Test fun extractsJsonWhenTheCliWrapsItInMarkdownFences() {
        val document = """
            CodeArts server API:
            ```json
            {"openapi":"3.1.0","info":{"title":"CodeArts","version":"1"},"paths":{"/health":{"get":{"summary":"Health"}}}}
            ```
        """.trimIndent()

        val summary = CodeArtsOpenApiSummary.parse(document)
        assertEquals(1, summary?.operationCount)
        assertEquals("GET /health", summary?.operations?.single()?.label)
    }

    @Test fun exportsCompactSummaryJsonForTheNativeDashboard() {
        val document = """{"openapi":"3.1.0","info":{"title":"CodeArts","version":"26.11.11"},"paths":{"/session":{"get":{"summary":"List sessions","tags":["Session"]},"post":{"summary":"Create session","tags":["Session"]}}}}"""
        val json = org.json.JSONObject(CodeArtsOpenApiSummary.parse(document)!!.toJson())

        assertEquals("CodeArts", json.getString("title"))
        assertEquals("26.11.11", json.getString("version"))
        assertEquals(2, json.getInt("operationCount"))
        assertEquals(2, json.getJSONArray("operations").length())
    }

    @Test fun marksWriteOperationsSeparatelyFromReadOnlyOperations() {
        val document = """{"openapi":"3.1.0","info":{"title":"CodeArts","version":"1"},"paths":{"/session":{"get":{},"post":{}}}}"""
        val operations = CodeArtsOpenApiSummary.parse(document)?.operations.orEmpty()
        assertTrue(operations.first { it.method == "GET" }.readOnly)
        assertTrue(!operations.first { it.method == "POST" }.readOnly)
    }
}


class CodeArtsOpenApiFilesTest {
    @Test fun storesGeneratedOpenApiUnderTheActiveCodeArtsCliDataDirectory() {
        val rootfs = java.io.File("/tmp/codearts-rootfs")
        assertEquals(
            java.io.File(rootfs, "root/.codeartsdoer/cli-data/codearts-openapi.raw"),
            CodeArtsOpenApiFiles.documentFile(rootfs),
        )
    }
}
