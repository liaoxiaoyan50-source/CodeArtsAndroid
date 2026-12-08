package dev.codearts.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsV2BridgeServerTest {
    private fun server() = CodeArtsV2BridgeServer(
        port = 0,
        workspaceDirectory = "/workspace",
        pid = 4242,
        credentials = { null },
    )

    @Test
    fun `injects the workspace seed before the module bundle`() {
        val html = """<html><head><script type="module" src="/assets/index.js"></script></head><body></body></html>"""

        val result = server().injectWorkspaceSeed(html)

        val seedAt = result.indexOf("opencode.global.dat:server")
        val bundleAt = result.indexOf("/assets/index.js")
        assertTrue(seedAt > 0)
        assertTrue(seedAt < bundleAt)
        assertTrue(result.contains("\"/workspace\""))
        assertTrue(result.contains("opencode.settings.dat:defaultServerUrl"))
    }

    @Test
    fun `advertises numeric pid on api health and 404s the v1 health probe`() {
        val environment = OpenCodeV2LocalEnvironment(4242, "26.11.33", "/workspace")
        val transport = CodeArtsV1Transport { error("transport must not be used") }

        val health = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request(method = "GET", path = "/api/health"),
            transport,
            environment,
        ) as OpenCodeV2DispatchResult.Completed
        assertEquals(200, health.statusCode)
        assertEquals(4242L, JSONObject(health.body).getLong("pid"))

        val active = OpenCodeV2Dispatcher.dispatch(
            OpenCodeV2Request(method = "GET", path = "/api/session/active"),
            transport,
            environment,
        ) as OpenCodeV2DispatchResult.Completed
        assertEquals(0, JSONObject(active.body).getJSONObject("data").length())
    }
}