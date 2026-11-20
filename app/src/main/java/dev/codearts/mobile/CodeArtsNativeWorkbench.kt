package dev.codearts.mobile

import org.json.JSONArray
import org.json.JSONObject

internal enum class CodeArtsFrontendRoute {
    INDEX,
    STYLESHEET,
    SCRIPT,
    FAVICON,
    OPENAPI_DOCUMENT,
    OPENAPI_SUMMARY,
    LOCAL_TERMINAL,
    TERMINAL_SCRIPT,
    TERMINAL_STYLESHEET,
    XTERM_SCRIPT,
    XTERM_STYLESHEET,
}

/**
 * Serves only the Android-owned CodeArts workbench shell. All real CodeArts API
 * requests, including /session, /provider, /pty and WebSocket upgrades, pass through
 * untouched to the official local CodeArts server.
 */
internal object CodeArtsFrontendRouter {
    fun resolve(method: String, scheme: String, host: String, port: Int, path: String): CodeArtsFrontendRoute? {
        if (!method.equals("GET", ignoreCase = true)) return null
        if (!scheme.equals("http", ignoreCase = true)) return null
        if (!host.equals("127.0.0.1", ignoreCase = true) &&
            !host.equals("localhost", ignoreCase = true)
        ) return null
        if (port != 4096) return null

        return when (path) {
            "/", "/index.html" -> CodeArtsFrontendRoute.INDEX
            "/codearts.css" -> CodeArtsFrontendRoute.STYLESHEET
            "/codearts.js" -> CodeArtsFrontendRoute.SCRIPT
            "/favicon.ico" -> CodeArtsFrontendRoute.FAVICON
            "/__codearts/openapi" -> CodeArtsFrontendRoute.OPENAPI_DOCUMENT
            "/__codearts/openapi-summary" -> CodeArtsFrontendRoute.OPENAPI_SUMMARY
            "/__codearts/terminal" -> CodeArtsFrontendRoute.LOCAL_TERMINAL
            "/terminal/terminal.js" -> CodeArtsFrontendRoute.TERMINAL_SCRIPT
            "/terminal/terminal.css" -> CodeArtsFrontendRoute.TERMINAL_STYLESHEET
            "/terminal/xterm.js" -> CodeArtsFrontendRoute.XTERM_SCRIPT
            "/terminal/xterm.css" -> CodeArtsFrontendRoute.XTERM_STYLESHEET
            else -> null
        }
    }
}

internal data class CodeArtsApiOperation(
    val method: String,
    val path: String,
    val operationId: String?,
    val summary: String?,
    val tags: List<String>,
) {
    val readOnly: Boolean
        get() = method in setOf("GET", "HEAD", "OPTIONS")

    val label: String
        get() = "$method $path"
}

internal data class CodeArtsOpenApiSummary(
    val openApiVersion: String?,
    val title: String?,
    val version: String?,
    val operationCount: Int,
    val tags: List<String>,
    val operations: List<CodeArtsApiOperation>,
) {
    fun toJson(): String = JSONObject()
        .put("openApiVersion", openApiVersion)
        .put("title", title)
        .put("version", version)
        .put("operationCount", operationCount)
        .put("tags", JSONArray(tags))
        .put(
            "operations",
            JSONArray().apply {
                operations.forEach { operation ->
                    put(
                        JSONObject()
                            .put("method", operation.method)
                            .put("path", operation.path)
                            .put("operationId", operation.operationId)
                            .put("summary", operation.summary)
                            .put("tags", JSONArray(operation.tags))
                            .put("readOnly", operation.readOnly),
                    )
                }
            },
        )
        .toString()
        
    companion object {
        private val HTTP_METHODS = setOf("get", "post", "put", "patch", "delete", "head", "options")

        /**
         * codearts generate prints the server's OpenAPI description and SDK examples.
         * Accept a pure JSON document or JSON enclosed in Markdown/text output.
         */
        fun parse(output: String): CodeArtsOpenApiSummary? {
            val document = extractDocument(output) ?: return null
            val paths = document.optJSONObject("paths") ?: return null
            val info = document.optJSONObject("info")
            val operations = mutableListOf<CodeArtsApiOperation>()
            val tags = linkedSetOf<String>()

            val pathIterator = paths.keys()
            while (pathIterator.hasNext()) {
                val path = pathIterator.next()
                val pathItem = paths.optJSONObject(path) ?: continue
                val methodIterator = pathItem.keys()
                while (methodIterator.hasNext()) {
                    val rawMethod = methodIterator.next()
                    val method = rawMethod.lowercase()
                    if (method !in HTTP_METHODS) continue
                    val operation = pathItem.optJSONObject(rawMethod) ?: continue
                    val operationTags = operation.optJSONArray("tags")
                    val tagValues = buildList {
                        if (operationTags != null) {
                            for (index in 0 until operationTags.length()) {
                                val tag = operationTags.optString(index).trim()
                                if (tag.isNotEmpty()) {
                                    add(tag)
                                    tags.add(tag)
                                }
                            }
                        }
                    }
                    operations += CodeArtsApiOperation(
                        method = method.uppercase(),
                        path = path,
                        operationId = operation.optString("operationId").takeIf(String::isNotBlank),
                        summary = operation.optString("summary").takeIf(String::isNotBlank),
                        tags = tagValues,
                    )
                }
            }

            if (operations.isEmpty()) return null
            return CodeArtsOpenApiSummary(
                openApiVersion = document.optString("openapi").takeIf(String::isNotBlank),
                title = info?.optString("title")?.takeIf(String::isNotBlank),
                version = info?.optString("version")?.takeIf(String::isNotBlank),
                operationCount = operations.size,
                tags = tags.sorted(),
                operations = operations.sortedWith(compareBy<CodeArtsApiOperation> { it.path }.thenBy { it.method }),
            )
        }

        private fun extractDocument(output: String): JSONObject? {
            // Scan balanced JSON objects so SDK snippets after the OpenAPI block do not
            // invalidate a valid leading document.
            var start = output.indexOf('{')
            while (start >= 0) {
                val end = matchingObjectEnd(output, start)
                if (end > start) {
                    val candidate = output.substring(start, end + 1)
                    val parsed = runCatching { JSONObject(candidate) }.getOrNull()
                    if (parsed?.optJSONObject("paths") != null) return parsed
                }
                start = output.indexOf('{', start + 1)
            }
            return null
        }

        private fun matchingObjectEnd(text: String, start: Int): Int {
            var depth = 0
            var inString = false
            var escaped = false
            for (index in start until text.length) {
                val char = text[index]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (char == '\\') {
                        escaped = true
                    } else if (char == '"') {
                        inString = false
                    }
                    continue
                }
                when (char) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return index
                    }
                }
            }
            return -1
        }
    }
}


internal object CodeArtsOpenApiFiles {
    fun documentFile(rootfs: java.io.File): java.io.File =
        java.io.File(rootfs, "root/.codeartsdoer/cli-data/codearts-openapi.raw")
}
