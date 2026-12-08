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
        workspaceDirectory: String = "/",
    ): OpenCodeV2ResponseTranslation {
        val verb = method.trim().uppercase()
        return when {
            path.matches(Regex("^/api/session/[^/]+/message$")) && verb == "GET" ->
                translateMessageList(body)
            path.matches(Regex("^/api/session/[^/]+/message/[^/]+$")) && verb == "GET" ->
                translateMessageDetail(body)
            path == "/api/session" && verb == "GET" -> translateSessionList(body)
            path == "/api/session" && verb == "POST" -> translateSessionDetail(body)
            path.matches(Regex("^/api/session/[^/]+$")) && verb == "GET" ->
                translateSessionDetail(body)
            path == "/api/project" && verb == "GET" -> translateProjectList(body)
            path == "/api/provider" && verb == "GET" ->
                translateProviderCatalog(body, workspaceDirectory)
            path == "/api/model" && verb == "GET" ->
                translateModelCatalog(body, workspaceDirectory)
            path == "/api/model/default" && verb == "GET" ->
                translateDefaultModel(body, workspaceDirectory)
            path == "/api/session" || path.matches(Regex("^/api/session/[^/]+$")) ->
                rejected(501, "No V2 response mapping for $verb $path")
            else -> rejected(501, "No verified V2 response mapping for $verb $path")
        }
    }

    private fun translateProjectList(body: String): OpenCodeV2ResponseTranslation {
        val projects = runCatching { JSONArray(body) }.getOrElse {
            return rejected(502, "CodeArts V1 project list response is not a JSON array")
        }
        val result = JSONArray()
        for (index in 0 until projects.length()) {
            val project = projects.optJSONObject(index)
                ?: return rejected(502, "CodeArts V1 project list contains a non-object item at index $index")
            val id = project.stringOrNull("id")
                ?: return rejected(502, "CodeArts V1 project at index $index has no id")
            val worktree = project.stringOrNull("worktree")
                ?: return rejected(502, "CodeArts V1 project at index $index has no worktree")
            val time = project.optJSONObject("time")?.let { JSONObject(it.toString()) }
                ?: JSONObject()
            val converted = JSONObject()
                .put("id", id)
                .put("canonical", worktree)
                .put("worktree", worktree)
                .put("time", time)
                .put("sandboxes", project.optJSONArray("sandboxes")?.let { JSONArray(it.toString()) } ?: JSONArray())
            result.put(converted)
        }
        return OpenCodeV2ResponseTranslation.Json(result.toString())
    }

    /**
     * CodeArts V1 /config exposes the same provider/model catalogue the V1 UI
     * renders. Its provider entries use models as an object map; V2 expects a
     * list payload wrapped with the requested location.
     */
    private fun translateProviderCatalog(
        body: String,
        workspaceDirectory: String,
    ): OpenCodeV2ResponseTranslation {
        val config = runCatching { JSONObject(body) }.getOrElse {
            return rejected(502, "CodeArts V1 config response is not a JSON object")
        }
        val providers = config.optJSONObject("provider") ?: JSONObject()
        val data = JSONArray()
        forKeys@ for (providerID in providers.keys()) {
            val provider = providers.optJSONObject(providerID) ?: continue@forKeys
            val models = JSONArray()
            provider.optJSONObject("models")?.let { modelMap ->
                for (modelID in modelMap.keys()) {
                    val model = modelMap.optJSONObject(modelID) ?: continue
                    models.put(
                        JSONObject()
                            .put("id", modelID)
                            .put("name", model.stringOrNull("name") ?: modelID),
                    )
                }
            }
            data.put(
                JSONObject()
                    .put("id", providerID)
                    .put("name", provider.stringOrNull("name") ?: providerID)
                    .put("models", models),
            )
        }
        return OpenCodeV2ResponseTranslation.Json(
            JSONObject()
                .put("location", JSONObject().put("directory", workspaceDirectory))
                .put("data", data)
                .toString(),
        )
    }

    private fun translateModelCatalog(
        body: String,
        workspaceDirectory: String,
    ): OpenCodeV2ResponseTranslation = OpenCodeV2ResponseTranslation.Json(
        JSONObject()
            .put("location", JSONObject().put("directory", workspaceDirectory))
            .put("data", modelList(body) ?: JSONArray())
            .toString(),
    )

    private fun translateDefaultModel(
        body: String,
        workspaceDirectory: String,
    ): OpenCodeV2ResponseTranslation {
        val models = modelList(body)
        val first = models?.optJSONObject(0)
        val data = if (first == null) {
            JSONObject.NULL
        } else {
            JSONObject()
                .put("providerID", first.optString("providerID"))
                .put("modelID", first.optString("id"))
        }
        return OpenCodeV2ResponseTranslation.Json(
            JSONObject()
                .put("location", JSONObject().put("directory", workspaceDirectory))
                .put("data", data)
                .toString(),
        )
    }

    private fun modelList(body: String): JSONArray? {
        val config = runCatching { JSONObject(body) }.getOrElse { return null }
        val providers = config.optJSONObject("provider") ?: return JSONArray()
        val models = JSONArray()
        for (providerID in providers.keys()) {
            val provider = providers.optJSONObject(providerID) ?: continue
            val modelMap = provider.optJSONObject("models") ?: continue
            for (modelID in modelMap.keys()) {
                val model = modelMap.optJSONObject(modelID) ?: continue
                models.put(
                    JSONObject()
                        .put("providerID", providerID)
                        .put("id", modelID)
                        .put("name", model.stringOrNull("name") ?: modelID),
                )
            }
        }
        return models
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

    private fun translateMessageList(body: String): OpenCodeV2ResponseTranslation {
        val messages = runCatching { JSONArray(body) }.getOrElse {
            return rejected(502, "CodeArts V1 message list response is not a JSON array")
        }
        val data = JSONArray()
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index)
                ?: return rejected(502, "CodeArts V1 message list contains a non-object item at index $index")
            val converted = toV2Message(message)
                ?: return rejected(502, "CodeArts V1 message at index $index uses unsupported content")
            data.put(converted)
        }
        val cursor = JSONObject()
            .put("previous", JSONObject.NULL)
            .put("next", JSONObject.NULL)
        return OpenCodeV2ResponseTranslation.Json(
            JSONObject().put("data", data).put("cursor", cursor).toString(),
        )
    }

    private fun translateMessageDetail(body: String): OpenCodeV2ResponseTranslation {
        val message = runCatching { JSONObject(body) }.getOrElse {
            return rejected(502, "CodeArts V1 message response is not a JSON object")
        }
        val converted = toV2Message(message)
            ?: return rejected(502, "CodeArts V1 message uses unsupported content")
        return OpenCodeV2ResponseTranslation.Json(JSONObject().put("data", converted).toString())
    }

    /**
     * CodeArts V1 returns { info, parts }. OpenCode V2 expects a discriminated
     * message object. Only text-only user messages and assistant text/reasoning
     * are losslessly represented by this first increment.
     */
    private fun toV2Message(v1: JSONObject): JSONObject? {
        val info = v1.optJSONObject("info") ?: return null
        val parts = v1.optJSONArray("parts") ?: return null
        val id = info.stringOrNull("id") ?: return null
        val created = info.optJSONObject("time")?.numberOrNull("created") ?: return null
        val time = JSONObject().put("created", created)
        info.optJSONObject("time")?.numberOrNull("completed")?.let { time.put("completed", it) }
        val role = info.stringOrNull("role") ?: return null

        return when (role) {
            "user" -> {
                val text = StringBuilder()
                for (index in 0 until parts.length()) {
                    val part = parts.optJSONObject(index) ?: return null
                    if (part.optBoolean("ignored", false)) continue
                    if (part.stringOrNull("type") != "text") return null
                    text.append(part.stringOrNull("text") ?: return null)
                }
                JSONObject()
                    .put("id", id)
                    .put("time", time)
                    .put("type", "user")
                    .put("text", text.toString())
                    .apply {
                        info.optJSONObject("metadata")?.let { put("metadata", JSONObject(it.toString())) }
                    }
            }

            "assistant" -> {
                if (info.has("error") && !info.isNull("error")) return null
                val agent = info.stringOrNull("agent") ?: return null
                val model = toV2MessageModel(info) ?: return null
                val content = JSONArray()
                for (index in 0 until parts.length()) {
                    val part = parts.optJSONObject(index) ?: return null
                    when (part.stringOrNull("type")) {
                        "text" -> content.put(
                            JSONObject()
                                .put("type", "text")
                                .put("text", part.stringOrNull("text") ?: return null),
                        )
                        "reasoning" -> {
                            val reasoning = JSONObject()
                                .put("type", "reasoning")
                                .put("text", part.stringOrNull("text") ?: return null)
                            val partTime = part.optJSONObject("time")
                            val start = partTime?.numberOrNull("start")
                            val end = partTime?.numberOrNull("end")
                            if (start != null) {
                                val reasoningTime = JSONObject().put("created", start)
                                end?.let { reasoningTime.put("completed", it) }
                                reasoning.put("time", reasoningTime)
                            }
                            content.put(reasoning)
                        }
                        else -> return null
                    }
                }
                val result = JSONObject()
                    .put("id", id)
                    .put("time", time)
                    .put("type", "assistant")
                    .put("agent", agent)
                    .put("model", model)
                    .put("content", content)
                info.numberOrNull("cost")?.let { result.put("cost", it) }
                info.optJSONObject("tokens")?.let { tokens ->
                    toV2Tokens(tokens)?.let { result.put("tokens", it) } ?: return null
                }
                info.stringOrNull("finish")
                    ?.takeIf { it in setOf("stop", "length", "tool-calls", "content-filter", "error", "unknown") }
                    ?.let { result.put("finish", it) }
                info.optJSONObject("metadata")?.let { result.put("metadata", JSONObject(it.toString())) }
                result
            }

            else -> null
        }
    }

    private fun toV2MessageModel(info: JSONObject): JSONObject? {
        val model = info.optJSONObject("model")
        val id = model?.stringOrNull("id") ?: info.stringOrNull("modelID") ?: return null
        val providerID = model?.stringOrNull("providerID") ?: info.stringOrNull("providerID") ?: return null
        val variant = model?.stringOrNull("variant") ?: info.stringOrNull("variant")
        return JSONObject()
            .put("id", id)
            .put("providerID", providerID)
            .apply { variant?.let { put("variant", it) } }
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
        if (!v1.stringOrNull("diff").isNullOrEmpty()) return null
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