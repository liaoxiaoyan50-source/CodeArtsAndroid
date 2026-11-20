package dev.codearts.mobile

import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the embedded OpenCode-derived web client's saved-server record for the
 * official CodeArts CLI loopback service.
 *
 * The client persists this list in localStorage under Persist.global("server"):
 * GLOBAL_STORAGE + ":" + key = "opencode.global.dat:server".
 *
 * The generated server password is ephemeral and replaced on every app service start.
 */
internal object CodeArtsWebClientBootstrap {
    const val STORAGE_KEY = "opencode.global.dat:server"
    const val LOCAL_SERVER_DISPLAY_NAME = "CodeArts 本地服务"

    fun mergeServerState(
        existingStateJson: String?,
        serverUrl: String,
        username: String,
        password: String,
    ): String {
        val normalizedUrl = normalizeUrl(serverUrl)
        require(normalizedUrl.startsWith("http://") || normalizedUrl.startsWith("https://")) {
            "CodeArts server URL must use HTTP or HTTPS"
        }
        require(username.isNotBlank()) { "CodeArts server username is required" }
        require(password.isNotBlank()) { "CodeArts server password is required" }

        val state = existingStateJson
            ?.takeIf(String::isNotBlank)
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: JSONObject()
        val previous = state.optJSONArray("list") ?: JSONArray()

        var existingLocal: Any? = null
        val otherServers = JSONArray()
        for (index in 0 until previous.length()) {
            val item = previous.opt(index) ?: continue
            val itemUrl = storedServerUrl(item)
            if (itemUrl != null && normalizeUrl(itemUrl) == normalizedUrl) {
                if (existingLocal == null) existingLocal = item
            } else {
                otherServers.put(item)
            }
        }

        val nextList = JSONArray()
            .put(connection(existingLocal, normalizedUrl, username, password))
        for (index in 0 until otherServers.length()) {
            nextList.put(otherServers.get(index))
        }

        state.put("list", nextList)
        if (!state.has("projects")) state.put("projects", JSONObject())
        if (!state.has("lastProject")) state.put("lastProject", JSONObject())
        if (!state.has("recentlyClosed")) state.put("recentlyClosed", JSONObject())
        return state.toString()
    }

    private fun connection(
        existing: Any?,
        url: String,
        username: String,
        password: String,
    ): JSONObject {
        val http = when (existing) {
            is JSONObject -> existing.optJSONObject("http")
            else -> null
        }

        val httpSettings = when {
            http != null -> JSONObject(http.toString())
            existing is JSONObject && existing.has("url") -> JSONObject(existing.toString())
            else -> JSONObject()
        }.put("url", url)
            .put("username", username)
            .put("password", password)

        val result = JSONObject()
            .put("type", "http")
            .put("displayName", LOCAL_SERVER_DISPLAY_NAME)
            .put("http", httpSettings)

        // Pairing can add a token-auth marker; this app always refreshes and uses the
        // server's current CODEARTS_SERVER_USERNAME / CODEARTS_SERVER_PASSWORD pair.
        result.remove("authToken")
        return result
    }

    private fun storedServerUrl(value: Any): String? = when (value) {
        is String -> value
        is JSONObject -> value.optJSONObject("http")?.optString("url")?.takeIf(String::isNotBlank)
            ?: value.optString("url").takeIf(String::isNotBlank)
        else -> null
    }

    private fun normalizeUrl(value: String): String = value.trim().trimEnd('/')
}
