package dev.codearts.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeV2RouteTranslatorTest {
    @Test
    fun `preserves V2 session list filters for V1 session list`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/session",
                query = mapOf("directory" to "/workspace", "limit" to "20", "search" to "demo", "subpath" to "modules/app"),
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("/session", forwarded.path)
        assertEquals(mapOf("directory" to "/workspace", "limit" to "20", "search" to "demo", "path" to "modules/app"), forwarded.query)
    }

    @Test
    fun `moves session create location directory into V1 query`() {
        val body = """{"location":{"directory":"/workspace"},"title":"Demo"}"""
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
        assertFalse(forwardedBody.has("parentID"))
    }



    @Test
    fun `maps supported session create fields and V2 permission rules to V1`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session",
                body = """{
                    "location":{"directory":"/workspace"},
                    "agent":"build",
                    "model":{"id":"gpt-4.1","providerID":"openai","variant":"fast"},
                    "metadata":{"issue":"42"},
                    "permissions":[{"action":"read","resource":"src/**","effect":"allow"}]
                }""",
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        val body = JSONObject(forwarded.body!!)
        assertEquals("build", body.getString("agent"))
        assertEquals("gpt-4.1", body.getJSONObject("model").getString("id"))
        assertEquals("42", body.getJSONObject("metadata").getString("issue"))
        assertFalse(body.has("permissions"))
        val rules = body.getJSONArray("permission")
        assertEquals("read", rules.getJSONObject(0).getString("permission"))
        assertEquals("src/**", rules.getJSONObject(0).getString("pattern"))
        assertEquals("allow", rules.getJSONObject(0).getString("action"))
    }

    @Test
    fun `rejects invalid V2 permission effects during session creation`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session",
                body = """{
                    "location":{"directory":"/workspace"},
                    "permissions":[{"action":"read","resource":"src/**","effect":"maybe"}]
                }""",
            ),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
    }

    @Test
    fun `ignores child session location because V2 inherits parent location`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session",
                body = """{"location":{"directory":"/ignored"},"title":"Child","parentID":"ses_parent"}""",
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertTrue(forwarded.query.isEmpty())
        val forwardedBody = JSONObject(forwarded.body!!)
        assertFalse(forwardedBody.has("location"))
        assertEquals("ses_parent", forwardedBody.getString("parentID"))
    }

    @Test
    fun `rejects session create fields not represented by V1 create contract`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session",
                body = """{"location":{"directory":"/workspace"},"unsupported":true}""",
            ),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
    }


    @Test
    fun `rejects V2 session list filters without V1 equivalents`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/session",
                query = mapOf("directory" to "/workspace", "archived" to "false"),
            ),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
        assertEquals(501, (result as OpenCodeV2Translation.Rejected).statusCode)
    }

    @Test
    fun `rejects V1 non-existent agent and provider detail routes`() {
        val agent = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/agent/build"),
        )
        val provider = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/provider/openai"),
        )

        assertTrue(agent is OpenCodeV2Translation.Rejected)
        assertTrue(provider is OpenCodeV2Translation.Rejected)
    }


    @Test
    fun `forwards only V2 message pagination limit to V1`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/session/ses_123/message",
                query = mapOf("limit" to "50"),
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("/session/ses_123/message", forwarded.path)
        assertEquals(mapOf("limit" to "50"), forwarded.query)
    }

    @Test
    fun `rejects V2 message cursor filters but forwards ordering`() {
        val cursor = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/session/ses_123/message",
                query = mapOf("cursor" to "opaque-v2-cursor"),
            ),
        )
        val order = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/session/ses_123/message",
                query = mapOf("order" to "asc"),
            ),
        )

        assertTrue(cursor is OpenCodeV2Translation.Rejected)
        assertEquals("asc", (order as OpenCodeV2Translation.Forward).request.query["order"])
    }

    @Test
    fun `converts V2 text prompt into V1 text part and preserves message id`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session/ses_123/prompt",
                body = """{"id":"msg_123","text":"Explain this project"}""",
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("/session/ses_123/prompt_async", forwarded.path)
        val forwardedBody = JSONObject(forwarded.body!!)
        assertEquals("msg_123", forwardedBody.getString("messageID"))
        val parts = forwardedBody.getJSONArray("parts")
        assertEquals(1, parts.length())
        assertEquals("text", parts.getJSONObject(0).getString("type"))
        assertEquals("Explain this project", parts.getJSONObject(0).getString("text"))
    }

    @Test
    fun `accepts the V2 prompt envelope with empty optional collections`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session/ses_123/prompt",
                body = """{"id":"msg_1","text":"hi","files":[],"agents":[],"metadata":{},"delivery":null,"resume":false}""",
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("/session/ses_123/prompt_async", forwarded.path)
        assertEquals("msg_1", JSONObject(forwarded.body!!).getString("messageID"))
    }

    @Test
    fun `rejects prompt attachments until file URI conversion exists`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session/ses_123/prompt",
                body = """{"text":"Inspect this","files":[{"uri":"file:///workspace/a.txt"}]}""",
            ),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
    }

    @Test
    fun `maps V2 interrupt to V1 abort`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "POST", path = "/api/session/ses_123/interrupt"),
        )

        assertEquals(
            "/session/ses_123/abort",
            (result as OpenCodeV2Translation.Forward).request.path,
        )
    }

    @Test
    fun `converts permission decision field to V1 response field`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "POST",
                path = "/api/session/ses_123/permission/perm_123/reply",
                body = """{"decision":"always"}""",
            ),
        )

        val forwarded = (result as OpenCodeV2Translation.Forward).request
        assertEquals("/session/ses_123/permissions/perm_123", forwarded.path)
        assertEquals("always", JSONObject(forwarded.body!!).getString("response"))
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
        assertEquals("/config", provider.request.path)
        assertEquals(emptyMap<String, String>(), provider.request.query)
    }

    @Test
    fun `keeps V2 info rejected but forwards event subscriptions to V1 stream`() {
        val info = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(method = "GET", path = "/api/info"),
        )
        val event = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/event",
                query = mapOf("location[directory]" to "/workspace"),
            ),
        )

        assertTrue(info is OpenCodeV2Translation.Rejected)
        assertEquals(501, (info as OpenCodeV2Translation.Rejected).statusCode)
        val forwarded = (event as OpenCodeV2Translation.Forward).request
        assertEquals("/event", forwarded.path)
        assertEquals(mapOf("directory" to "/workspace"), forwarded.query)
    }

    @Test
    fun `rejects V2 event type filters unsupported by legacy event stream`() {
        val result = OpenCodeV2RouteTranslator.translate(
            OpenCodeV2Request(
                method = "GET",
                path = "/api/event",
                query = mapOf("types" to "session.status"),
            ),
        )

        assertTrue(result is OpenCodeV2Translation.Rejected)
        assertEquals(501, (result as OpenCodeV2Translation.Rejected).statusCode)
    }

    @Test
    fun `rejects unknown V2 routes and unsupported methods`() {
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