package dev.codearts.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeV2ResponseTranslatorTest {
    @Test
    fun `wraps V1 session detail in V2 data envelope and renames directory`() {
        val v1 = """
            {
              "id":"ses_123",
              "slug":"demo-session",
              "projectID":"prj_123",
              "directory":"/workspace/demo",
              "path":"modules/app",
              "title":"Demo",
              "version":"1.19.6",
              "agent":"build",
              "model":{"id":"gpt-4.1","providerID":"openai","variant":"fast"},
              "cost":1.5,
              "tokens":{"input":10,"output":20,"reasoning":2,"cache":{"read":3,"write":4}},
              "time":{"created":100,"updated":200,"archived":300},
              "permission":[
                {"permission":"read","pattern":"src/**","action":"allow"}
              ],
              "metadata":{"task":"adapter"}
            }
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_123",
            body = v1,
        )

        val translated = JSONObject((result as OpenCodeV2ResponseTranslation.Json).body)
        val data = translated.getJSONObject("data")
        assertEquals("ses_123", data.getString("id"))
        assertEquals("prj_123", data.getString("projectID"))
        assertEquals("/workspace/demo", data.getJSONObject("location").getString("directory"))
        assertEquals("modules/app", data.getString("subpath"))
        assertEquals("openai", data.getJSONObject("model").getString("providerID"))
        assertEquals(300L, data.getJSONObject("time").getLong("archived"))
        assertFalse(data.has("directory"))
        assertFalse(data.has("slug"))
        assertFalse(data.has("version"))

        val permissions = data.getJSONArray("permissions")
        val permission = permissions.getJSONObject(0)
        assertEquals("read", permission.getString("action"))
        assertEquals("src/**", permission.getString("resource"))
        assertEquals("allow", permission.getString("effect"))
        assertFalse(permission.has("permission"))
        assertFalse(permission.has("pattern"))
    }

    @Test
    fun `fills required V2 cost and token usage defaults when V1 omits them`() {
        val v1 = """
            {
              "id":"ses_123",
              "projectID":"prj_123",
              "directory":"/workspace",
              "title":"Empty session",
              "time":{"created":100,"updated":100}
            }
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_123",
            body = v1,
        )

        val data = JSONObject((result as OpenCodeV2ResponseTranslation.Json).body).getJSONObject("data")
        assertEquals(0.0, data.getDouble("cost"), 0.0)
        val tokens = data.getJSONObject("tokens")
        assertEquals(0, tokens.getInt("input"))
        assertEquals(0, tokens.getInt("output"))
        assertEquals(0, tokens.getInt("reasoning"))
        assertEquals(0, tokens.getJSONObject("cache").getInt("read"))
        assertEquals(0, tokens.getJSONObject("cache").getInt("write"))
    }

    @Test
    fun `wraps V1 session list in V2 data and empty pagination cursors`() {
        val v1 = """
            [
              {
                "id":"ses_1","projectID":"prj_1","directory":"/workspace",
                "title":"First","time":{"created":1,"updated":2}
              },
              {
                "id":"ses_2","projectID":"prj_1","directory":"/workspace",
                "title":"Second","time":{"created":3,"updated":4}
              }
            ]
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session",
            body = v1,
        )

        val translated = JSONObject((result as OpenCodeV2ResponseTranslation.Json).body)
        val data = translated.getJSONArray("data")
        assertEquals(2, data.length())
        assertEquals("ses_1", data.getJSONObject(0).getString("id"))
        assertEquals("ses_2", data.getJSONObject(1).getString("id"))
        val cursor = translated.getJSONObject("cursor")
        assertTrue(cursor.isNull("previous"))
        assertTrue(cursor.isNull("next"))
    }

    @Test
    fun `rejects V1 session response without required V2 identity fields`() {
        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_123",
            body = """{"id":"ses_123","directory":"/workspace","title":"No project","time":{"created":1,"updated":2}}""",
        )

        assertTrue(result is OpenCodeV2ResponseTranslation.Rejected)
        assertEquals(502, (result as OpenCodeV2ResponseTranslation.Rejected).statusCode)
    }


    @Test
    fun `rejects V1 revert diff that has no equivalent V2 file representation`() {
        val v1 = """
            {
              "id":"ses_123",
              "projectID":"prj_123",
              "directory":"/workspace",
              "title":"Reverted session",
              "time":{"created":100,"updated":200},
              "revert":{"messageID":"msg_1","snapshot":"snap_1","diff":"--- a/file\n+++ b/file"}
            }
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_123",
            body = v1,
        )

        assertTrue(result is OpenCodeV2ResponseTranslation.Rejected)
        assertEquals(502, (result as OpenCodeV2ResponseTranslation.Rejected).statusCode)
    }

    @Test
    fun `rejects malformed upstream response instead of fabricating a session`() {
        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_123",
            body = """{"error":"not found"}""",
        )

        assertTrue(result is OpenCodeV2ResponseTranslation.Rejected)
    }

    @Test
    fun `converts provider catalogue from V1 config and still rejects agent responses`() {
        val provider = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/provider",
            body = """{"provider":{"demo":{"name":"Demo","models":{"m1":{"name":"Model One"}}}}}""",
            workspaceDirectory = "/workspace",
        )
        val agent = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/agent",
            body = "[]",
        )

        assertTrue(provider is OpenCodeV2ResponseTranslation.Json)
        val payload = JSONObject((provider as OpenCodeV2ResponseTranslation.Json).body)
        assertEquals("/workspace", payload.getJSONObject("location").getString("directory"))
        val first = payload.getJSONArray("data").getJSONObject(0)
        assertEquals("demo", first.getString("id"))
        assertEquals("m1", first.getJSONArray("models").getJSONObject(0).getString("id"))
        assertTrue(agent is OpenCodeV2ResponseTranslation.Rejected)
    }

    @Test
    fun `rejects unsupported methods for session list response shape`() {
        val result = OpenCodeV2ResponseTranslator.translate(
            method = "POST",
            path = "/api/session",
            body = "[]",
        )

        assertTrue(result is OpenCodeV2ResponseTranslation.Rejected)
    }
}