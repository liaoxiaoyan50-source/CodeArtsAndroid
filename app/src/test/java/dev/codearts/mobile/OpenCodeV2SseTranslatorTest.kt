package dev.codearts.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeV2SseTranslatorTest {
    @Test
    fun `translates V1 session status event envelope to V2 data event`() {
        val result = OpenCodeV2SseTranslator.translateFrame(
            """data: {"id":"evt_123","type":"session.status","properties":{"sessionID":"ses_1","status":{"type":"busy"}}}""",
            receivedAtMillis = 123456L,
        )

        val frame = (result as OpenCodeV2SseTranslation.Frame).value
        assertTrue(frame.startsWith("data: "))
        assertTrue(frame.endsWith("\n\n"))
        val event = JSONObject(frame.removePrefix("data: ").trim())
        assertEquals("evt_123", event.getString("id"))
        assertEquals(123456L, event.getLong("created"))
        assertEquals("session.status", event.getString("type"))
        assertEquals("ses_1", event.getJSONObject("data").getString("sessionID"))
        assertTrue(event.has("data"))
        assertTrue(!event.has("properties"))
    }

    @Test
    fun `maps legacy server instance disposal name to V2 global disposed event`() {
        val result = OpenCodeV2SseTranslator.translateFrame(
            """data: {"id":"evt_124","type":"server.instance.disposed","properties":{}}""",
            receivedAtMillis = 200L,
        )

        val event = JSONObject(
            (result as OpenCodeV2SseTranslation.Frame).value.removePrefix("data: ").trim(),
        )
        assertEquals("global.disposed", event.getString("type"))
        assertEquals(0, event.getJSONObject("data").length())
    }

    @Test
    fun `forwards durable V1 events with the V2 envelope`() {
        val result = OpenCodeV2SseTranslator.translateFrame(
            """data: {"id":"evt_125","type":"session.text.delta","properties":{"sessionID":"ses_1","text":"hi"}}""",
            receivedAtMillis = 300L,
        )

        val event = JSONObject(
            (result as OpenCodeV2SseTranslation.Frame).value.removePrefix("data: ").trim(),
        )
        assertEquals("session.text.delta", event.getString("type"))
        assertEquals("hi", event.getJSONObject("data").getString("text"))
    }

    @Test
    fun `forwards unknown event types instead of dropping live updates`() {
        val result = OpenCodeV2SseTranslator.translateFrame(
            """data: {"id":"evt_126","type":"new.event.type","properties":{}}""",
            receivedAtMillis = 300L,
        )

        val event = JSONObject(
            (result as OpenCodeV2SseTranslation.Frame).value.removePrefix("data: ").trim(),
        )
        assertEquals("new.event.type", event.getString("type"))
    }

    @Test
    fun `converts legacy JSON heartbeat event to V2 SSE heartbeat comment`() {
        val result = OpenCodeV2SseTranslator.translateFrame(
            """data: {"id":"evt_128","type":"server.heartbeat","properties":{}}""",
            receivedAtMillis = 600L,
        )

        assertEquals(": heartbeat\n\n", (result as OpenCodeV2SseTranslation.Frame).value)
    }

    @Test
    fun `ignores SSE heartbeat comments without producing a V2 event`() {
        val result = OpenCodeV2SseTranslator.translateFrame(": heartbeat\n\n", receivedAtMillis = 400L)

        assertTrue(result is OpenCodeV2SseTranslation.Ignored)
    }

    @Test
    fun `accepts multiple data lines as one JSON event payload`() {
        val result = OpenCodeV2SseTranslator.translateFrame(
            "data: {\"id\":\"evt_127\",\n" +
                "data: \"type\":\"vcs.branch.updated\",\"properties\":{\"branch\":\"main\"}}",
            receivedAtMillis = 500L,
        )

        val event = JSONObject(
            (result as OpenCodeV2SseTranslation.Frame).value.removePrefix("data: ").trim(),
        )
        assertEquals("main", event.getJSONObject("data").getString("branch"))
    }

    @Test
    fun `synthesizes event IDs when V1 omits them and still rejects malformed JSON`() {
        val missingId = OpenCodeV2SseTranslator.translateFrame(
            """data: {"type":"session.status","properties":{}}""",
            receivedAtMillis = 1L,
        )
        val malformed = OpenCodeV2SseTranslator.translateFrame(
            "data: {not-json}",
            receivedAtMillis = 1L,
        )

        val event = JSONObject(
            (missingId as OpenCodeV2SseTranslation.Frame).value.removePrefix("data: ").trim(),
        )
        assertTrue(event.getString("id").startsWith("evt_"))
        assertEquals("session.status", event.getString("type"))
        assertTrue(malformed is OpenCodeV2SseTranslation.Rejected)
    }
}