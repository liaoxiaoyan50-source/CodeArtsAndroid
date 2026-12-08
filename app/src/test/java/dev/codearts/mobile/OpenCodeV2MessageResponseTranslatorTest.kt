package dev.codearts.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeV2MessageResponseTranslatorTest {
    @Test
    fun `converts V1 user text parts to V2 user message text`() {
        val v1 = """
            {
              "info":{"id":"msg_1","sessionID":"ses_1","role":"user","time":{"created":100}},
              "parts":[
                {"id":"prt_1","sessionID":"ses_1","messageID":"msg_1","type":"text","text":"Hello ","ignored":false},
                {"id":"prt_2","sessionID":"ses_1","messageID":"msg_1","type":"text","text":"world","ignored":false},
                {"id":"prt_3","sessionID":"ses_1","messageID":"msg_1","type":"text","text":"hidden","ignored":true}
              ]
            }
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_1/message/msg_1",
            body = v1,
        )

        val data = JSONObject((result as OpenCodeV2ResponseTranslation.Json).body).getJSONObject("data")
        assertEquals("msg_1", data.getString("id"))
        assertEquals("user", data.getString("type"))
        assertEquals("Hello world", data.getString("text"))
        assertEquals(100L, data.getJSONObject("time").getLong("created"))
    }

    @Test
    fun `converts V1 assistant text and reasoning parts to V2 assistant content`() {
        val v1 = """
            {
              "info":{
                "id":"msg_2","sessionID":"ses_1","role":"assistant",
                "time":{"created":100,"completed":200},
                "agent":"build","modelID":"gpt-4.1","providerID":"openai",
                "cost":0.2,
                "tokens":{"input":12,"output":8,"reasoning":3,"cache":{"read":2,"write":1}}
              },
              "parts":[
                {"id":"prt_1","sessionID":"ses_1","messageID":"msg_2","type":"text","text":"Answer"},
                {"id":"prt_2","sessionID":"ses_1","messageID":"msg_2","type":"reasoning","text":"Reasoned","time":{"start":110,"end":150}}
              ]
            }
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_1/message/msg_2",
            body = v1,
        )

        val data = JSONObject((result as OpenCodeV2ResponseTranslation.Json).body).getJSONObject("data")
        assertEquals("assistant", data.getString("type"))
        assertEquals("build", data.getString("agent"))
        assertEquals("gpt-4.1", data.getJSONObject("model").getString("id"))
        val content = data.getJSONArray("content")
        assertEquals(2, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("Answer", content.getJSONObject(0).getString("text"))
        assertEquals("reasoning", content.getJSONObject(1).getString("type"))
        assertEquals(110L, content.getJSONObject(1).getJSONObject("time").getLong("created"))
        assertEquals(150L, content.getJSONObject(1).getJSONObject("time").getLong("completed"))
    }

    @Test
    fun `wraps converted message history in V2 data and cursors`() {
        val v1 = """
            [{
              "info":{"id":"msg_1","sessionID":"ses_1","role":"user","time":{"created":100}},
              "parts":[{"id":"prt_1","sessionID":"ses_1","messageID":"msg_1","type":"text","text":"Hi"}]
            }]
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_1/message",
            body = v1,
        )

        val translated = JSONObject((result as OpenCodeV2ResponseTranslation.Json).body)
        assertEquals(1, translated.getJSONArray("data").length())
        assertTrue(translated.getJSONObject("cursor").isNull("previous"))
        assertTrue(translated.getJSONObject("cursor").isNull("next"))
    }

    @Test
    fun `rejects user attachments until URI payloads can be converted safely`() {
        val v1 = """
            {
              "info":{"id":"msg_1","sessionID":"ses_1","role":"user","time":{"created":100}},
              "parts":[{"id":"prt_1","sessionID":"ses_1","messageID":"msg_1","type":"file","mime":"text/plain","url":"file:///workspace/a.txt"}]
            }
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_1/message/msg_1",
            body = v1,
        )

        assertTrue(result is OpenCodeV2ResponseTranslation.Rejected)
    }

    @Test
    fun `rejects unsupported assistant tool parts rather than dropping tool state`() {
        val v1 = """
            {
              "info":{
                "id":"msg_2","sessionID":"ses_1","role":"assistant","time":{"created":100},
                "agent":"build","modelID":"gpt-4.1","providerID":"openai"
              },
              "parts":[{
                "id":"prt_1","sessionID":"ses_1","messageID":"msg_2","type":"tool",
                "callID":"call_1","tool":"bash","state":{"status":"running","input":{}}
              }]
            }
        """.trimIndent()

        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_1/message/msg_2",
            body = v1,
        )

        assertTrue(result is OpenCodeV2ResponseTranslation.Rejected)
    }

    @Test
    fun `rejects malformed V1 message envelopes`() {
        val result = OpenCodeV2ResponseTranslator.translate(
            method = "GET",
            path = "/api/session/ses_1/message/msg_1",
            body = """{"role":"user","text":"Hi"}""",
        )

        assertTrue(result is OpenCodeV2ResponseTranslation.Rejected)
    }
}
