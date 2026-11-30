package dev.codearts.mobile

import org.json.JSONArray
import org.json.JSONObject

internal sealed interface OpenCodeV2ResponseTranslation {
    data class Json(val body: String) : OpenCodeV2ResponseTranslation
    data class Rejected(val statusCode: Int, val reason: String) : OpenCodeV2ResponseTranslation
}

/**
 * Translates the response models used by the supported CodeArts V1 session
 * endpoints into the pinned OpenCode V2.4.2 response schemas.
 *
 * Unsupported route families are rejected. This is intentionally separate
 * from request translation so the future HTTP bridge must opt into both sides.
 */
internal object OpenCodeV2ResponseTranslator {
    fun translate(
        method: String,
        path: String,
        body: String,
    ): OpenCodeV2ResponseTranslation {
        val verb = method.trim().uppercase()
        return when {
            path == "/api/session" && verb == "GET" -> translateSessionList(body)
            path == "/api/session" && verb == "POST" -> translateSessionDetail(body)
            path.matches(Regex("^/api/session/[^/]+$")) && verb == "GET" ->
                translateSessionDetail(body)
            path == "/api/session" || path.matches(Regex("^/api/session/[^/]+$")) ->
                rejected(501, "No V2 response mapping for $verb $path")
            else -> rejected(501, "No verified V2 response mapping for $verb $path")
        }
    }

    private fun translateSessionList(body: String): OpenCodeV2ResponseTranslation {
        val sessions = runCatching { JSONArray(body) }.getOrElse {
            return rejected(502, "CodeArts V1 session list response is not a JSON array")
        }
        val data = JSONArray()
        for (index in 0 until sessions.length()) {
            val session = sessions.optJSONObject(index)
                ?: return rejected(502, "CodeArts V1 session list contains a non-object item at index $index")
            val converted = toV2Session(session)
                ?: return rejected(502, "CodeArts V1 session at index $index cannot satisfy the V2 Session.Info contract")
            data.put(converted)
        }

        val cursor = JSONObject()
            .put("previous", JSONObject.NULL)
            .put("next", JSONObject.NULL)
        return OpenCodeV2ResponseTranslation.Json(
            JSONObject().put("data", data).put("cursor", cursor).toString(),
        )
    }

    private fun translateSessionDetail(body: String): OpenCodeV2ResponseTranslation {
        val session = runCatching { JSONObject(body) }.getOrElse {
            return rejected(502, "CodeArts V1 session response is not a JSON object")
        }
        val converted = toV2Session(session)
            ?: return rejected(502, "CodeArts V1 session cannot satisfy the V2 Session.Info contract")
        return OpenCodeV2ResponseTranslation.Json(
            JSONObject().put("data", converted).toString(),
        )
    }

    private fun toV2Session(v1: JSONObject): JSONObject? {
        val id = v1.stringOrNull("id") ?: return null
        val projectID = v1.stringOrNull("projectID") ?: return null
        val directory = v1.stringOrNull("directory") ?: return null
        val title = v1.stringOrNull("title") ?: return null
        if (!id.startsWith("ses") || !directory.startsWith("/") || directory.contains('\u0000')) {
            return null
        }

        val v1Time = v1.optJSONObject("time") ?: return null
        val created = v1Time.numberOrNull("created") ?: return null
        val updated = v1Time.numberOrNull("updated") ?: return null
        val time = JSONObject()
            .put("created", created)
            .put("updated", updated)
        v1Time.numberOrNull("archived")?.let { time.put("archived", it) }

        val result = JSONObject()
            .put("id", id)
            .put("projectID", projectID)
            .put("title", title)
            .put("location", JSONObject().put("directory", directory))
            .put("cost", v1.numberOrNull("cost") ?: 0)
            .put("tokens", toV2Tokens(v1.optJSONObject("tokens")) ?: return null)
            .put("time", time)

        v1.stringOrNull("parentID")?.let { result.put("parentID", it) }
        v1.stringOrNull("agent")?.let { result.put("agent", it) }
        v1.stringOrNull("path")?.takeIf(::isRelativeSubpath)?.let { result.put("subpath", it) }
        v1.optJSONObject("metadata")?.let { result.put("metadata", JSONObject(it.toString())) }

        if (v1.has("model") && !v1.isNull("model")) {
            val model = toV2Model(v1.optJSONObject("model")) ?: return null
            result.put("model", model)
        }

        if (v1.has("permission") && !v1.isNull("permission")) {
            val permissions = toV2Permissions(v1.optJSONArray("permission")) ?: return null
            result.put("permissions", permissions)
        }

        if (v1.has("revert") && !v1.isNull("revert")) {
            val revert = toV2Revert(v1.optJSONObject("revert")) ?: return null
            result.put("revert", revert)
        }

        return result
    }

    private fun toV2Tokens(v1: JSONObject?): JSONObject? {
        if (v1 == null) {
            return JSONObject()
                .put("input", 0)
                .put("output", 0)
                .put("reasoning", 0)
                .put("cache", JSONObject().put("read", 0).put("write", 0))
        }

        val cache = v1.optJSONObject("cache") ?: return null
        val input = v1.numberOrNull("input") ?: return null
        val output = v1.numberOrNull("output") ?: return null
        val reasoning = v1.numberOrNull("reasoning") ?: return null
        val read = cache.numberOrNull("read") ?: return null
        val write = cache.numberOrNull("write") ?: return null
        return JSONObject()
            .put("input", input)
            .put("output", output)
            .put("reasoning", reasoning)
            .put("cache", JSONObject().put("read", read).put("write", write))
    }

    private fun toV2Model(v1: JSONObject?): JSONObject? {
        if (v1 == null) return null
        val id = v1.stringOrNull("id") ?: return null
        val providerID = v1.stringOrNull("providerID") ?: return null
        return JSONObject()
            .put("id", id)
            .put("providerID", providerID)
            .apply { v1.stringOrNull("variant")?.let { put("variant", it) } }
    }

    private fun toV2Permissions(v1: JSONArray?): JSONArray? {
        if (v1 == null) return null
        val result = JSONArray()
        for (index in 0 until v1.length()) {
            val rule = v1.optJSONObject(index) ?: return null
            val permission = rule.stringOrNull("permission") ?: return null
            val pattern = rule.stringOrNull("pattern") ?: return null
            val action = rule.stringOrNull("action") ?: return null
            if (action !in setOf("allow", "deny", "ask")) return null
            result.put(
                JSONObject()
                    .put("action", permission)
                    .put("resource", pattern)
                    .put("effect", action),
            )
        }
        return result
    }

    private fun toV2Revert(v1: JSONObject?): JSONObject? {
        if (v1 == null) return null
        val messageID = v1.stringOrNull("messageID") ?: return null
        return JSONObject()
            .put("messageID", messageID)
            .apply {
                v1.stringOrNull("partID")?.let { put("partID", it) }
                v1.stringOrNull("snapshot")?.let { put("snapshot", it) }
            }
    }

    private fun isRelativeSubpath(value: String): Boolean =
        value.isNotBlank() && !value.startsWith("/") &&
            value.split('/').none { it == ".." || it.isBlank() }

    private fun JSONObject.stringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return opt(key) as? String
    }

    private fun JSONObject.numberOrNull(key: String): Number? {
        if (!has(key) || isNull(key)) return null
        return opt(key) as? Number
    }

    private fun rejected(statusCode: Int, reason: String) =
        OpenCodeV2ResponseTranslation.Rejected(statusCode, reason)
}
