package dev.codearts.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeV2SseFrameBufferTest {
    private val idleFrame =
        "data: {\"id\":\"evt_1\",\"type\":\"session.idle\",\"properties\":{}}\n\n"

    private fun frameValue(result: OpenCodeV2SseTranslation): String {
        return (result as OpenCodeV2SseTranslation.Frame).value
    }

    @Test
    fun `reassembles a frame split on every character`() {
        val buffer = OpenCodeV2SseFrameBuffer()
        val results = idleFrame.map { char -> buffer.append(char.toString(), 1000L) }.flatten()

        assertEquals(1, results.size)
        val payload = JSONObject(frameValue(results.single()).removePrefix("data: ").trim())
        assertEquals("session.idle", payload.getString("type"))
        assertTrue(payload.has("created"))
        assertEquals(0, buffer.pendingChars)
    }

    @Test
    fun `accepts CRLF frame separators`() {
        val buffer = OpenCodeV2SseFrameBuffer()
        val results = buffer.append(idleFrame.replace("\n", "\r\n"), 1000L)

        assertEquals(1, results.size)
        assertTrue(frameValue(results.single()).startsWith("data: "))
    }

    @Test
    fun `translates several frames arriving in one chunk`() {
        val buffer = OpenCodeV2SseFrameBuffer()
        val results = buffer.append(idleFrame + idleFrame.replace("evt_1", "evt_2"), 1000L)

        assertEquals(2, results.size)
        assertEquals(0, buffer.pendingChars)
    }

    @Test
    fun `keeps a partial frame buffered until the separator arrives`() {
        val buffer = OpenCodeV2SseFrameBuffer()
        val head = "data: {\"id\":\"evt_1\",\"type\":\"sess"

        assertTrue(buffer.append(head, 1000L).isEmpty())
        assertEquals(head.length, buffer.pendingChars)

        val results = buffer.append("ion.idle\",\"properties\":{}}\n\n", 1000L)
        assertEquals(1, results.size)
        assertEquals(0, buffer.pendingChars)
    }

    @Test
    fun `ignores comment-only heartbeats`() {
        val buffer = OpenCodeV2SseFrameBuffer()
        val results = buffer.append(": ping\n\n", 1000L)

        assertEquals(listOf<OpenCodeV2SseTranslation>(OpenCodeV2SseTranslation.Ignored), results)
    }

    @Test
    fun `rejects an oversized frame and resets the buffer`() {
        val buffer = OpenCodeV2SseFrameBuffer(maxFrameChars = 120)
        val rejected = buffer.append("x".repeat(200), 1000L)

        assertEquals(1, rejected.size)
        assertEquals(502, (rejected.single() as OpenCodeV2SseTranslation.Rejected).statusCode)
        assertEquals(0, buffer.pendingChars)

        val recovered = buffer.append(idleFrame, 2000L)
        assertEquals(1, recovered.size)
        assertEquals(0, buffer.pendingChars)
    }

    @Test
    fun `drops the incomplete tail on reset`() {
        val buffer = OpenCodeV2SseFrameBuffer()
        buffer.append("data: {\"id\":\"evt_1\"", 1000L)
        assertTrue(buffer.pendingChars > 0)

        buffer.reset()

        assertEquals(0, buffer.pendingChars)
        assertEquals(1, buffer.append(idleFrame, 2000L).size)
    }
}
