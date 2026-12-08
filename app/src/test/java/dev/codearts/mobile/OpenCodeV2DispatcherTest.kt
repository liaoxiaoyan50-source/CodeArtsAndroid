package dev.codearts.mobile

import java.io.IOException
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeV2DispatcherTest {
    private val sessionList = """
        [
          {"id":"ses_1","projectID":"prj_1","directory":"/workspace","title":"One","time":{"created":10,"updated":20}},
          {"id":"ses_2","projectID":"prj_1","directory":"/workspace","title":"Two","time":{"created":30,"updated":40}}
        ]
    """.trimIndent()

    @Test
    fun `completes a session list through the V1 transport`() {
        var forwarded: CodeArtsV1Request? = null
        val transport = CodeArtsV1Transport { request ->
            forwarded = request
            CodeArtsV1Response(200, sessionList, "application/json")
        }

        val result = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request("GET", "/api/session", mapOf("directory" to "/workspace")),
            transport,
        )

        assertEquals(
            CodeArtsV1Request("GET", "/session", mapOf("directory" to "/workspace")),
            forwarded,
        )
        val completed = result as OpenCodeV2DispatchResult.Completed
        assertEquals(200, completed.statusCode)
        assertEquals("application/json", completed.contentType)
        val data = JSONObject(completed.body).getJSONArray("data")
        assertEquals(2, data.length())
        assertEquals("ses_1", data.getJSONObject(0).getString("id"))
    }

    @Test
    fun `returns the forwarded V1 request for the V2 event stream`() {
        val transport = CodeArtsV1Transport { throw AssertionError("event stream must not be buffered") }

        val result = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request("GET", "/api/event"),
            transport,
        )

        val stream = result as OpenCodeV2DispatchResult.Stream
        assertEquals("/event", stream.request.path)
        assertEquals("GET", stream.request.method)
    }

    @Test
    fun `maps an upstream error status to an explicit 502`() {
        val transport = CodeArtsV1Transport { CodeArtsV1Response(401, "{}") }

        val result = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request("GET", "/api/session"),
            transport,
        )

        val rejected = result as OpenCodeV2DispatchResult.Rejected
        assertEquals(502, rejected.statusCode)
        assertTrue(rejected.reason.contains("HTTP 401"))
    }

    @Test
    fun `maps a loopback transport failure to an explicit 502`() {
        val transport = CodeArtsV1Transport { throw IOException("connection refused") }

        val result = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request("GET", "/api/session"),
            transport,
        )

        val rejected = result as OpenCodeV2DispatchResult.Rejected
        assertEquals(502, rejected.statusCode)
        assertTrue(rejected.reason.contains("connection refused"))
    }

    @Test
    fun `rejects a route whose V2 response shape is not verified yet`() {
        val transport = CodeArtsV1Transport { CodeArtsV1Response(200, "{}") }

        val result = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request("PATCH", "/api/session/ses_1", body = "{}"),
            transport,
        )

        val rejected = result as OpenCodeV2DispatchResult.Rejected
        assertEquals(501, rejected.statusCode)
        assertTrue(rejected.reason.contains("PATCH /api/session/ses_1"))
    }

    @Test
    fun `rejects the server-info route without calling the CLI`() {
        val transport = CodeArtsV1Transport { throw AssertionError("CLI must not be called") }

        val result = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request("GET", "/api/info"),
            transport,
        )

        val rejected = result as OpenCodeV2DispatchResult.Rejected
        assertEquals(501, rejected.statusCode)
    }

    @Test
    fun `builds a server-side Basic Auth header`() {
        val expected = "Basic " + Base64.getEncoder()
            .encodeToString("alice:s3cret".toByteArray(Charsets.UTF_8))

        assertEquals(expected, CodeArtsV1BasicAuth.header("alice", "s3cret"))
    }

    @Test
    fun `refuses blank Basic Auth credentials`() {
        val failures = listOf(
            runCatching { CodeArtsV1BasicAuth.header("", "s3cret") }.isFailure,
            runCatching { CodeArtsV1BasicAuth.header("alice", " ") }.isFailure,
        )

        assertTrue(failures.all { it })
    }
}
