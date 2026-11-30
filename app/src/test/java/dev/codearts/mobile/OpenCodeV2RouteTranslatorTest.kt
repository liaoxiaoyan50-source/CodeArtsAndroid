package dev.codearts.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeV2RouteTranslatorTest {
    @Test
    fun `maps health route to CodeArts global health`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/health"),
        )

        assertEquals(
            CodeArtsV1Request(method = "GET", path = "/global/health"),
            (result as OpenCodeV2Translation.Forward).request,
        )
    }

    @Test
    fun `preserves session list filters`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/session",
                query = mapOf("directory" to "/workspace", "limit" to "20", "archived" to "false"),
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("/session", forwarded.path)
        assertEquals(mapOf("directory" to "/workspace", "limit" to "20", "archived" to "false"), forwarded.query)
    }

    @Test
    fun `moves session create location directory into V1 query`() {
        val body = """{"location":{"directory":"/workspace"},"title":"Demo","parentID":"ses_parent"}"""
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "POST", path = "/api/session", body = body),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("POST", forwarded.method)
        assertEquals("/session", forwarded.path)
        assertEquals(mapOf("directory" to "/workspace"), forwarded.query)
        val forwardedBody = JSONObject(forwarded.body!!)
        assertFalse(forwardedBody.has("location"))
        assertEquals("Demo", forwardedBody.getString("title"))
        assertEquals("ses_parent", forwardedBody.getString("parentID"))
    }

    @Test
    fun `rejects session creation without an absolute location`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session",
                body = """{"location":{"directory":"relative/path"}}""",
            ),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
    }

    @Test
    fun `maps prompt to CodeArts asynchronous prompt endpoint`() {
        val body = """{"parts":[{"type":"text","text":"Explain this project"}]}"""
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session/ses_123/prompt",
                body = body,
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("/session/ses_123/prompt_async", forwarded.path)
        assertEquals(body, forwarded.body)
    }

    @Test
    fun `maps session status before matching session id routes`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/session/status"),
        )

        assertEquals(
            "/session/status",
            (result as OpenCodeV2Translation.Forward).request.path,
        )
    }

    @Test
    fun `maps agent and provider locations to V1 directory query`() {
        val agent = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/agent",
                query = mapOf("location[directory]" to "/workspace"),
            ),
        ) as OpenCodeV2Translation.Forward
        val provider = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/provider",
                query = mapOf("location[directory]" to "/workspace"),
            ),
        ) as OpenCodeV2Translation.Forward

        assertEquals("/agent", agent.request.path)
        assertEquals(mapOf("directory" to "/workspace"), agent.request.query)
        assertEquals("/provider", provider.request.path)
        assertEquals(mapOf("directory" to "/workspace"), provider.request.query)
    }

    @Test
    fun `refuses V2 event stream until event schemas are translated`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/event"),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
        assertEquals(501, (result as OpenCodeV2Translation.Rejected).statusCode)
    }

    @Test
    fun `rejects unknown routes and unsupported methods`() {
        val unknown = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/not-a-real-route"),
        )
        val wrongMethod = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/session/ses_123/prompt"),
        )

        assertTrue(unknown is OpenCodeV2Translation.Rejected)
        assertTrue(wrongMethod is OpenCodeV2Translation.Rejected)
    }

    @Test
    fun `rejects conflicting directory query and body location`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session",
                query = mapOf("directory" to "/other"),
                body = """{"location":{"directory":"/workspace"}}""",
            ),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
    }
}
