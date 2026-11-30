package dev.codearts.mobile

import org.json.JSONObject

/**
 * Minimal, explicit V2-to-CodeArts-V1 HTTP request model.
 *
 * The adapter deliberately forwards only routes whose V1 counterpart is known.
 * A route that needs event or payload translation is rejected until that
 * translation has a dedicated implementation and regression tests.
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

/**
 * Resolves the first Stage 1 set of OpenCode V2 routes to the installed
 * CodeArts CLI's V1-compatible API.
 *
 * This class is intentionally transport-independent so route behavior can be
 * tested without an Android device or a live CodeArts process.
 */
internal object OpenCodeV2RouteTranslator {
    private const val API_PREFIX = "/api/"

    fun translate(request: OpenCodeV2Request): OpenCodeV2Translation {
        val method = request.method.trim().uppercase()
        if (method.isEmpty()) {
            return rejected(400, "HTTP method is required")
        }
        if (!request.path.startsWith(API_PREFIX) || request.path == API_PREFIX) {
            return rejected(404, "Only OpenCode V2 /api routes are handled by this adapter")
        }

        val v2Path = request.path.removePrefix("/api")
        if (v2Path == "/event") {
            return rejected(501, "V2 event envelopes require an explicit V1-to-V2 event translator")
        }

        if (v2Path == "/health") {
            return forwardOnly(method, "GET", "/global/health", request)
        }

        if (v2Path == "/session") {
            return when (method) {
                "GET" -> forward(method, "/session", normalizeQuery(request.query, allowLocation = false), request.body)
                "POST" -> translateSessionCreate(request)
                else -> rejected(405, "Method $method is not supported for /api/session")
            }
        }

        if (v2Path == "/session/status") {
            return forwardOnly(method, "GET", "/session/status", request)
        }

        val segments = v2Path.removePrefix("/").split("/")
        if (segments.firstOrNull() == "session" && segments.size >= 2) {
            val sessionID = segments[1]
            if (!isSafePathSegment(sessionID)) {
                return rejected(400, "Invalid session ID path segment")
            }
            val suffix = segments.drop(2)
            val targetPath = "/session/${sessionID}"
            return when {
                suffix.isEmpty() -> when (method) {
                    "GET", "PATCH", "DELETE" -> forward(method, targetPath, request.query, request.body)
                    else -> rejected(405, "Method $method is not supported for a session resource")
                }

                suffix == listOf("message") && method == "GET" ->
                    forward(method, "$targetPath/message", request.query, request.body)

                suffix.size == 2 && suffix[0] == "message" && method == "GET" &&
                    isSafePathSegment(suffix[1]) ->
                    forward(method, "$targetPath/message/${suffix[1]}", request.query, request.body)

                suffix == listOf("prompt") && method == "POST" ->
                    translatePrompt(request, "$targetPath/prompt_async")

                suffix == listOf("abort") && method == "POST" ->
                    forward(method, "$targetPath/abort", request.query, request.body)

                suffix == listOf("fork") && method == "POST" ->
                    forward(method, "$targetPath/fork", request.query, request.body)

                suffix == listOf("diff") && method == "GET" ->
                    forward(method, "$targetPath/diff", request.query, request.body)

                suffix == listOf("children") && method == "GET" ->
                    forward(method, "$targetPath/children", request.query, request.body)

                suffix == listOf("todo") && method == "GET" ->
                    forward(method, "$targetPath/todo", request.query, request.body)

                suffix == listOf("command") && method == "POST" ->
                    forward(method, "$targetPath/command", request.query, request.body)

                suffix.size == 2 && suffix[0] == "permissions" &&
                    method == "POST" && isSafePathSegment(suffix[1]) ->
                    forward(method, "$targetPath/permissions/${suffix[1]}", request.query, request.body)

                suffix == listOf("prompt") || suffix == listOf("abort") ||
                    suffix == listOf("fork") || suffix == listOf("diff") ||
                    suffix == listOf("children") || suffix == listOf("todo") ||
                    suffix == listOf("command") ->
                    rejected(405, "Method $method is not supported for $v2Path")

                else -> rejected(501, "No verified CodeArts V1 mapping for $v2Path")
            }
        }

        if (segments.firstOrNull() == "agent") {
            return when {
                segments.size == 1 && method == "GET" ->
                    forward(method, "/agent", normalizeQuery(request.query, allowLocation = true), request.body)
                segments.size == 2 && method == "GET" && isSafePathSegment(segments[1]) ->
                    forward(method, "/agent/${segments[1]}", normalizeQuery(request.query, allowLocation = true), request.body)
                else -> rejected(501, "No verified CodeArts V1 mapping for $v2Path")
            }
        }

        if (segments.firstOrNull() == "provider") {
            return when {
                segments.size == 1 && method == "GET" ->
                    forward(method, "/provider", normalizeQuery(request.query, allowLocation = true), request.body)
                segments.size == 2 && method == "GET" && isSafePathSegment(segments[1]) ->
                    forward(method, "/provider/${segments[1]}", normalizeQuery(request.query, allowLocation = true), request.body)
                else -> rejected(501, "No verified CodeArts V1 mapping for $v2Path")
            }
        }

        val simpleGetRoutes = setOf(
            "/file",
            "/file/content",
            "/file/status",
            "/find",
            "/find/file",
            "/find/symbol",
        )
        if (v2Path in simpleGetRoutes) {
            return forwardOnly(method, "GET", v2Path, request)
        }

        return rejected(501, "No verified CodeArts V1 mapping for $v2Path")
    }

    private fun translateSessionCreate(request: OpenCodeV2Request): OpenCodeV2Translation {
        if (request.body.isNullOrBlank()) {
            return rejected(400, "Session creation requires a JSON location.directory")
        }

        val body = runCatching { JSONObject(request.body) }.getOrElse {
            return rejected(400, "Session creation body must be valid JSON")
        }
        val location = body.optJSONObject("location")
            ?: return rejected(400, "Session creation requires location.directory")
        val directory = location.optString("directory", "").trim()
        if (!directory.startsWith("/") || directory.any { it == '\u0000' }) {
            return rejected(400, "location.directory must be an absolute path")
        }
        if (location.keys().asSequence().any { it != "directory" }) {
            return rejected(501, "Unsupported session location fields cannot be discarded")
        }

        val queryDirectory = request.query["directory"]
        if (queryDirectory != null && queryDirectory != directory) {
            return rejected(400, "Conflicting directory values in query and request body")
        }
        val query = request.query.toMutableMap().apply { put("directory", directory) }
        body.remove("location")
        return forward("POST", "/session", query, body.toString())
    }

    private fun translatePrompt(request: OpenCodeV2Request, targetPath: String): OpenCodeV2Translation {
        if (request.body.isNullOrBlank()) {
            return rejected(400, "Prompt body is required")
        }
        val body = runCatching { JSONObject(request.body) }.getOrElse {
            return rejected(400, "Prompt body must be valid JSON")
        }
        if (body.optJSONArray("parts") == null) {
            return rejected(400, "Prompt body must contain a parts array")
        }
        return forward("POST", targetPath, request.query, request.body)
    }

    private fun normalizeQuery(
        query: Map<String, String>,
        allowLocation: Boolean,
    ): Map<String, String>? {
        val locationDirectory = query["location[directory]"] ?: return query
        if (!allowLocation) return null
        val currentDirectory = query["directory"]
        if (currentDirectory != null && currentDirectory != locationDirectory) return null
        return query.toMutableMap().apply {
            remove("location[directory]")
            put("directory", locationDirectory)
        }
    }

    private fun forwardOnly(
        actualMethod: String,
        expectedMethod: String,
        targetPath: String,
        request: OpenCodeV2Request,
    ): OpenCodeV2Translation {
        if (actualMethod != expectedMethod) {
            return rejected(405, "Method $actualMethod is not supported for ${request.path}")
        }
        return forward(actualMethod, targetPath, request.query, request.body)
    }

    private fun forward(
        method: String,
        path: String,
        query: Map<String, String>?,
        body: String?,
    ): OpenCodeV2Translation {
        if (query == null) {
            return rejected(400, "Conflicting or unsupported location query parameters")
        }
        return OpenCodeV2Translation.Forward(
            CodeArtsV1Request(method = method, path = path, query = query, body = body),
        )
    }

    private fun isSafePathSegment(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && !value.contains('\\') && !value.contains('\u0000')

    private fun rejected(statusCode: Int, reason: String) =
        OpenCodeV2Translation.Rejected(statusCode, reason)
}
