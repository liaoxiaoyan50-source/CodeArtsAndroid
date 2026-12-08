package dev.codearts.mobile

import org.json.JSONArray
import org.json.JSONObject

/**
 * Transport-independent request model for OpenCode V2 -> CodeArts V1.
 * Forward describes the V1 request only; a matching response transformer is
 * still required before V1 data can be exposed through the V2 WebView.
 */
internal data class OpenCodeV2Request(
    val method: String,
    val path: String,
    val query: Map<String, String> = emptyMap(),
    val body: String? = null,
)

internal data class CodeArtsV1Request(
    val method: String,
    val path: String,
    val query: Map<String, String> = emptyMap(),
    val body: String? = null,
)

internal sealed interface OpenCodeV2Translation {
    data class Forward(val request: CodeArtsV1Request) : OpenCodeV2Translation
    data class Rejected(val statusCode: Int, val reason: String) : OpenCodeV2Translation
}

/** Explicit allowlist for the first V2 request-translation slice. */
internal object OpenCodeV2RouteTranslator {
    private const val API_PREFIX = "/api/"

    fun translate(request: OpenCodeV2Request): OpenCodeV2Translation {
        val method = request.method.trim().uppercase()
        if (method.isEmpty()) return rejected(400, "HTTP method is required")
        if (!request.path.startsWith(API_PREFIX)) {
            return rejected(404, "Only OpenCode V2 /api routes are handled by this adapter")
        }

        val v2Path = request.path.removePrefix("/api")
        if (v2Path == "/info") {
            return rejected(501, "V2 server-info requires a local runtime identity and configuration response")
        }
        if (v2Path == "/event") {
            if (method != "GET") return rejected(405, "Only GET is supported for the V2 event stream")
            val allowedQuery = setOf("directory", "location[directory]", "workspace")
            if (request.query.keys.any { it !in allowedQuery }) {
                return rejected(501, "The V1 event stream cannot apply V2 event type filters")
            }
            val query = normalizeLocationQuery(request.query) ?: return conflictingDirectory()
            return forward(method, "/event", query, request.body)
        }

        if (v2Path == "/session") {
            return when (method) {
                "GET" -> translateSessionListRequest(request)
                "POST" -> translateSessionCreate(request)
                else -> rejected(405, "Method $method is not supported for /api/session")
            }
        }

        if (v2Path == "/project" && method == "GET") {
            return forward(method, "/project", request.query, request.body)
        }

        if (v2Path == "/provider" && method == "GET") {
            // CodeArts V1 exposes the configured provider/model catalogue through
            // /config; /provider triggers a network model refresh and is not used.
            return forward("GET", "/config", emptyMap(), null)
        }

        if (v2Path == "/model" && method == "GET") {
            return forward("GET", "/config", emptyMap(), null)
        }

        if (v2Path == "/model/default" && method == "GET") {
            return forward("GET", "/config", emptyMap(), null)
        }

        val segments = v2Path.removePrefix("/").split("/")
        when (segments.firstOrNull()) {
            "session" -> {
                if (segments.size < 2 || !isSafePathSegment(segments[1])) {
                    return rejected(400, "Invalid session ID path segment")
                }
                val sessionID = segments[1]
                val suffix = segments.drop(2)
                val targetPath = "/session/$sessionID"

                if (suffix.isEmpty()) {
                    return when (method) {
                        "GET", "PATCH", "DELETE" -> forward(method, targetPath, request.query, request.body)
                        else -> rejected(405, "Method $method is not supported for a session resource")
                    }
                }
                if (suffix == listOf("message") && method == "GET") {
                    return translateMessageListRequest(request, "$targetPath/message")
                }
                if (suffix.size == 2 && suffix[0] == "message" &&
                    method == "GET" && isSafePathSegment(suffix[1])
                ) {
                    return forward(method, "$targetPath/message/" + suffix[1], request.query, request.body)
                }

                return when {
                    suffix == listOf("prompt") && method == "POST" ->
                        translatePrompt(request, "$targetPath/prompt_async")

                    suffix == listOf("interrupt") && method == "POST" -> {
                        if (request.query.isNotEmpty()) {
                            rejected(501, "The V2 interrupt resume query has no verified V1 equivalent")
                        } else {
                            forward(method, "$targetPath/abort", emptyMap(), request.body)
                        }
                    }

                    suffix.size == 3 && suffix[0] == "permission" &&
                        suffix[2] == "reply" && method == "POST" &&
                        isSafePathSegment(suffix[1]) ->
                        translatePermissionReply(request, "$targetPath/permissions/" + suffix[1])

                    else -> rejected(
                        if (isKnownSessionRoute(suffix)) 405 else 501,
                        "No verified V1 request/response mapping for " + request.method + " " + request.path,
                    )
                }
            }

            "agent" -> {
                if (method != "GET") return rejected(405, "Only GET is supported for V2 agent routes")
                if (segments.size != 1) {
                    return rejected(501, "CodeArts V1 exposes only the agent list route")
                }
                val query = normalizeLocationQuery(request.query) ?: return conflictingDirectory()
                return forward(method, "/agent", query, request.body)
            }

            "provider" -> {
                if (method != "GET") return rejected(405, "Only GET is supported for V2 provider routes")
                if (segments.size != 1) {
                    return rejected(501, "CodeArts V1 exposes only the provider list route")
                }
                val query = normalizeLocationQuery(request.query) ?: return conflictingDirectory()
                return forward(method, "/provider", query, request.body)
            }

            else -> return rejected(501, "No verified V1 request/response mapping for $v2Path")
        }
    }

    private fun translateMessageListRequest(
        request: OpenCodeV2Request,
        targetPath: String,
    ): OpenCodeV2Translation {
        val allowed = setOf("limit", "order")
        if (request.query.keys.any { it !in allowed }) {
            return rejected(501, "V2 message cursor, order and type filters have no verified V1 equivalent")
        }
        val limit = request.query["limit"]
        if (limit != null && limit.toLongOrNull()?.let { it >= 0 } != true) {
            return rejected(400, "Message limit must be a non-negative integer")
        }
        return forward("GET", targetPath, request.query, request.body)
    }

    private fun translateSessionListRequest(request: OpenCodeV2Request): OpenCodeV2Translation {
        val allowed = setOf("directory", "limit", "order", "search", "subpath")
        if (request.query.keys.any { it !in allowed }) {
            return rejected(501, "V2 session filters other than directory, limit, order, search and subpath have no V1 equivalent")
        }
        val directory = request.query["directory"]
        if (directory != null && !directory.startsWith("/")) {
            return rejected(400, "Session directory must be an absolute path")
        }
        val query = request.query.toMutableMap()
        val subpath = query.remove("subpath")
        if (subpath != null) {
            if (subpath.startsWith("/") || subpath.split('/').any { it == ".." || it.isBlank() }) {
                return rejected(400, "Session subpath must be a normalized relative path")
            }
            query["path"] = subpath
        }
        return forward("GET", "/session", query, request.body)
    }

    private fun translateSessionCreate(request: OpenCodeV2Request): OpenCodeV2Translation {
        val rawBody = request.body?.takeIf { it.isNotBlank() }
            ?: return rejected(400, "Session creation body is required")
        val body = runCatching { JSONObject(rawBody) }.getOrElse {
            return rejected(400, "Session creation body must be valid JSON")
        }

        val allowedFields = setOf("id", "parentID", "title", "agent", "model", "location", "metadata", "permissions")
        if (body.keys().asSequence().any { it !in allowedFields }) {
            return rejected(501, "Session create contains fields without a verified V1 equivalent")
        }
        if (body.has("id")) {
            return rejected(501, "Client-supplied V2 session IDs are not supported by the V1 create mapping")
        }
        if (body.has("permissions") && !body.isNull("permissions")) {
            val permissions = toV1PermissionRules(body.optJSONArray("permissions"))
                ?: return rejected(400, "V2 session permissions must contain valid action/resource/effect rules")
            body.remove("permissions")
            body.put("permission", permissions)
        }

        val query = request.query.toMutableMap()
        val parentID = if (body.has("parentID") && !body.isNull("parentID")) {
            body.optString("parentID").takeIf { it.isNotBlank() }
        } else {
            null
        }
        if (body.has("location") && !body.isNull("location")) {
            val location = body.optJSONObject("location")
                ?: return rejected(400, "Session location must be an object")
            if (location.keys().asSequence().any { it != "directory" }) {
                return rejected(501, "Unsupported V2 location fields cannot be discarded")
            }
            val directory = location.optString("directory", "").trim()
            if (parentID == null) {
                if (!directory.startsWith("/") || directory.any { it == '\u0000' }) {
                    return rejected(400, "location.directory must be an absolute path")
                }
                val existingDirectory = query["directory"]
                if (existingDirectory != null && existingDirectory != directory) {
                    return rejected(400, "Conflicting directory values in query and request body")
                }
                query["directory"] = directory
            }
            // OpenCode V2 ignores location when parentID is set; the V1 parent
            // session already supplies the working directory.
            body.remove("location")
        } else if (parentID == null) {
            return rejected(400, "Session creation requires location.directory or parentID")
        }

        return forward("POST", "/session", query, body.toString())
    }

    private fun toV1PermissionRules(rules: JSONArray?): JSONArray? {
        if (rules == null) return null
        val result = JSONArray()
        for (index in 0 until rules.length()) {
            val rule = rules.optJSONObject(index) ?: return null
            if (rule.keys().asSequence().any { it !in setOf("action", "resource", "effect") }) return null
            val permission = rule.optString("action").takeIf(String::isNotBlank) ?: return null
            val pattern = rule.optString("resource").takeIf(String::isNotBlank) ?: return null
            val effect = rule.optString("effect")
            if (effect !in setOf("allow", "deny", "ask")) return null
            result.put(
                JSONObject()
                    .put("permission", permission)
                    .put("pattern", pattern)
                    .put("action", effect),
            )
        }
        return result
    }

    private fun translatePrompt(
        request: OpenCodeV2Request,
        targetPath: String,
    ): OpenCodeV2Translation {
        val rawBody = request.body?.takeIf { it.isNotBlank() }
            ?: return rejected(400, "Prompt body is required")
        val body = runCatching { JSONObject(rawBody) }.getOrElse {
            return rejected(400, "Prompt body must be valid JSON")
        }
        val allowedFields = setOf("id", "text", "files", "agents", "metadata", "delivery", "resume")
        if (body.keys().asSequence().any { it !in allowedFields }) {
            return rejected(501, "Prompt contains fields without a verified V1 equivalent")
        }
        if (!isNullOrEmpty(body, "files")) {
            return rejected(501, "Prompt file attachments are not translated yet")
        }
        val agent = body.optJSONArray("agents")
        if (agent != null && agent.length() > 0) {
            return rejected(501, "Prompt agent selection is not translated yet")
        }
        if (body.optBoolean("resume", false)) {
            return rejected(501, "Prompt resume is not translated yet")
        }
        val text = body.optString("text", "")
        if (text.isBlank()) return rejected(400, "Prompt text must not be blank")

        val parts = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        val v1Body = JSONObject().put("parts", parts)
        if (body.has("id") && !body.isNull("id")) {
            v1Body.put("messageID", body.getString("id"))
        }
        return forward("POST", targetPath, request.query, v1Body.toString())
    }

    private fun translatePermissionReply(
        request: OpenCodeV2Request,
        targetPath: String,
    ): OpenCodeV2Translation {
        val rawBody = request.body?.takeIf { it.isNotBlank() }
            ?: return rejected(400, "Permission reply body is required")
        val body = runCatching { JSONObject(rawBody) }.getOrElse {
            return rejected(400, "Permission reply body must be valid JSON")
        }
        if (body.keys().asSequence().any { it !in setOf("decision", "message") }) {
            return rejected(501, "Unsupported permission reply fields cannot be discarded")
        }
        if (body.has("message") && !body.isNull("message") && body.optString("message").isNotBlank()) {
            return rejected(501, "Permission reply message is not supported by the V1 response endpoint")
        }
        val decision = body.optString("decision", "")
        if (decision !in setOf("once", "always", "reject")) {
            return rejected(400, "Permission decision must be once, always or reject")
        }
        val v1Body = JSONObject().put("response", decision)
        return forward("POST", targetPath, request.query, v1Body.toString())
    }

    private fun normalizeLocationQuery(query: Map<String, String>): Map<String, String>? {
        val locationDirectory = query["location[directory]"] ?: return query
        val currentDirectory = query["directory"]
        if (currentDirectory != null && currentDirectory != locationDirectory) return null
        return query.toMutableMap().apply {
            remove("location[directory]")
            put("directory", locationDirectory)
        }
    }

    private fun isNullOrEmpty(body: JSONObject, key: String): Boolean {
        if (!body.has(key) || body.isNull(key)) return true
        return when (val value = body.opt(key)) {
            is JSONArray -> value.length() == 0
            is String -> value.isBlank()
            is JSONObject -> value.length() == 0
            else -> false
        }
    }

    private fun isKnownSessionRoute(suffix: List<String>): Boolean =
        suffix in listOf(
            listOf("fork"), listOf("agent"), listOf("model"), listOf("move"),
            listOf("command"), listOf("diff"), listOf("permission"), listOf("interrupt"),
        )

    private fun isSafePathSegment(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." &&
            !value.contains('/') && !value.contains('\\') && !value.contains('\u0000')

    private fun conflictingDirectory() =
        rejected(400, "Conflicting V2 location.directory and V1 directory query values")

    private fun forward(
        method: String,
        path: String,
        query: Map<String, String>,
        body: String?,
    ): OpenCodeV2Translation =
        OpenCodeV2Translation.Forward(CodeArtsV1Request(method, path, query, body))

    private fun rejected(statusCode: Int, reason: String) =
        OpenCodeV2Translation.Rejected(statusCode, reason)
}