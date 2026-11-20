package dev.codearts.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsWebClientBootstrapTest {
    @Test fun createsLocalCodeArtsConnectionWhenNoServerStateExists() {
        val state = JSONObject(
            CodeArtsWebClientBootstrap.mergeServerState(
                existingStateJson = null,
                serverUrl = "http://127.0.0.1:4096/",
                username = "mobile-user",
                password = "ephemeral-password",
            ),
        )

        val connection = state.getJSONArray("list").getJSONObject(0)
        assertEquals("http", connection.getString("type"))
        assertEquals("CodeArts 本地服务", connection.getString("displayName"))
        assertEquals("http://127.0.0.1:4096", connection.getJSONObject("http").getString("url"))
        assertEquals("mobile-user", connection.getJSONObject("http").getString("username"))
        assertEquals("ephemeral-password", connection.getJSONObject("http").getString("password"))
        assertTrue(state.getJSONObject("projects").length() == 0)
    }

    @Test fun replacesStaleLocalCredentialsAndKeepsOtherServersAndProjectState() {
        val existing = JSONObject()
            .put(
                "list",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "http")
                            .put("displayName", "Old local")
                            .put(
                                "http",
                                JSONObject()
                                    .put("url", "http://127.0.0.1:4096/")
                                    .put("username", "old-user")
                                    .put("password", "old-password"),
                            ),
                    )
                    .put(
                        JSONObject()
                            .put("type", "http")
                            .put(
                                "http",
                                JSONObject()
                                    .put("url", "https://dev.example.test")
                                    .put("username", "remote-user")
                                    .put("password", "remote-password"),
                            ),
                    ),
            )
            .put("projects", JSONObject().put("remote", JSONArray().put("keep-project")))
            .put("lastProject", JSONObject().put("remote", "/repo"))
            .put("recentlyClosed", JSONObject().put("remote", JSONArray()))
            .put("unrelated", JSONObject().put("keep", true))

        val state = JSONObject(
            CodeArtsWebClientBootstrap.mergeServerState(
                existingStateJson = existing.toString(),
                serverUrl = "http://127.0.0.1:4096",
                username = "new-user",
                password = "new-password",
            ),
        )
        val list = state.getJSONArray("list")

        assertEquals(2, list.length())
        val local = list.getJSONObject(0)
        assertEquals("CodeArts 本地服务", local.getString("displayName"))
        assertEquals("new-user", local.getJSONObject("http").getString("username"))
        assertEquals("new-password", local.getJSONObject("http").getString("password"))
        assertEquals("https://dev.example.test", list.getJSONObject(1).getJSONObject("http").getString("url"))
        assertEquals("keep-project", state.getJSONObject("projects").getJSONArray("remote").getString(0))
        assertEquals("/repo", state.getJSONObject("lastProject").getString("remote"))
        assertTrue(state.getJSONObject("unrelated").getBoolean("keep"))
    }

    @Test fun convertsLegacyStringEntryIntoAuthenticatedHttpConnection() {
        val existing = JSONObject()
            .put("list", JSONArray().put("http://127.0.0.1:4096"))
            .toString()

        val state = JSONObject(
            CodeArtsWebClientBootstrap.mergeServerState(
                existingStateJson = existing,
                serverUrl = "http://127.0.0.1:4096",
                username = "mobile-user",
                password = "new-password",
            ),
        )
        val list = state.getJSONArray("list")

        assertEquals(1, list.length())
        assertEquals("mobile-user", list.getJSONObject(0).getJSONObject("http").getString("username"))
        assertEquals("new-password", list.getJSONObject(0).getJSONObject("http").getString("password"))
    }

    @Test fun updatesLegacyHttpBaseShapeWithoutDuplicatingServer() {
        val existing = JSONObject()
            .put(
                "list",
                JSONArray().put(
                    JSONObject()
                        .put("url", "http://127.0.0.1:4096/")
                        .put("username", "old-user")
                        .put("password", "old-password"),
                ),
            )
            .toString()

        val state = JSONObject(
            CodeArtsWebClientBootstrap.mergeServerState(
                existingStateJson = existing,
                serverUrl = "http://127.0.0.1:4096",
                username = "mobile-user",
                password = "new-password",
            ),
        )
        val list = state.getJSONArray("list")

        assertEquals(1, list.length())
        val connection = list.getJSONObject(0)
        assertEquals("http", connection.getString("type"))
        assertEquals("http://127.0.0.1:4096", connection.getJSONObject("http").getString("url"))
        assertEquals("mobile-user", connection.getJSONObject("http").getString("username"))
        assertEquals("new-password", connection.getJSONObject("http").getString("password"))
    }

    @Test fun invalidStoredJsonRecoversWithoutCarryingCorruptData() {
        val state = JSONObject(
            CodeArtsWebClientBootstrap.mergeServerState(
                existingStateJson = "{broken",
                serverUrl = "http://127.0.0.1:4096",
                username = "mobile-user",
                password = "new-password",
            ),
        )

        assertEquals(1, state.getJSONArray("list").length())
        assertFalse(state.has("unrelated"))
    }

    @Test fun exposesTheOpenCodeGlobalServerStoreKeyUsedByTheEmbeddedWebClient() {
        assertEquals("opencode.global.dat:server", CodeArtsWebClientBootstrap.STORAGE_KEY)
    }
}
