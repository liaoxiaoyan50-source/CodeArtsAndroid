package dev.codearts.mobile

import org.json.JSONArray
import org.json.JSONObject

internal data class CodeArtsApiOperation(
    val method: String,
    val path: String,
    val operationId: String?,
    val summary: String?,
    val tags: List<String>,
)

internal data class CodeArtsApiContractSummary(
    val openApiVersion: String?,
    val title: String?,
    val version: String?,
    val operationCount: Int,
    val tags: List<String>,
    val operations: List<CodeArtsApiOperation>,
)

/**
 * Extracts the OpenAPI JSON emitted by `codearts generate`.
 *
 * The CLI may append JavaScript SDK examples after the JSON document. Exported
 * documents drop example/default payloads and redact any exact credential values
 * supplied by the caller before they are written to shared storage.
 */
internal object CodeArtsApiContract {
    private val httpMethods = setOf("get", "post", "put", "patch", "delete", "head", "options")
    private val omittedSampleKeys = setOf("example", "examples", "default")

    fun parse(output: String): CodeArtsApiContractSummary? {
        val document = safeDocument(output, emptyList()) ?: return null
        val paths = document.optJSONObject("paths") ?: return null
        val info = document.optJSONObject("info")
        val operations = mutableListOf<CodeArtsApiOperation>()
        val allTags = linkedSetOf<String>()

        val pathIterator = paths.keys()
        while (pathIterator.hasNext()) {
            val path = pathIterator.next()
            val pathItem = paths.optJSONObject(path) ?: continue
            val methodIterator = pathItem.keys()
            while (methodIterator.hasNext()) {
                val rawMethod = methodIterator.next()
                val method = rawMethod.lowercase()
                if (method !in httpMethods) continue
                val operation = pathItem.optJSONObject(rawMethod) ?: continue
                val tags = operation.optJSONArray("tags").toStringList()
                allTags.addAll(tags)
                operations += CodeArtsApiOperation(
                    method = method.uppercase(),
                    path = path,
                    operationId = operation.optString("operationId").takeIf(String::isNotBlank),
                    summary = operation.optString("summary").takeIf(String::isNotBlank),
                    tags = tags,
                )
            }
        }
        if (operations.isEmpty()) return null

        return CodeArtsApiContractSummary(
            openApiVersion = document.optString("openapi").takeIf(String::isNotBlank),
            title = info?.optString("title")?.takeIf(String::isNotBlank),
            version = info?.optString("version")?.takeIf(String::isNotBlank),
            operationCount = operations.size,
            tags = allTags.sorted(),
            operations = operations.sortedWith(compareBy<CodeArtsApiOperation> { it.path }.thenBy { it.method }),
        )
    }

    fun safeDocument(output: String, secrets: List<String>): JSONObject? {
        val document = extractDocument(output) ?: return null
        sanitizeObject(document, secrets)
        return document.takeIf { it.optJSONObject("paths") != null }
    }

    private fun sanitizeObject(value: JSONObject, secrets: List<String>) {
        val iterator = value.keys()
        val keys = mutableListOf<String>()
        while (iterator.hasNext()) keys += iterator.next()
        keys.forEach { key ->
            if (key.lowercase() in omittedSampleKeys) {
                value.remove(key)
                return@forEach
            }
            when (val child = value.opt(key)) {
                is JSONObject -> sanitizeObject(child, secrets)
                is JSONArray -> sanitizeArray(child, secrets)
                is String -> value.put(key, redact(child, secrets))
            }
        }
    }

    private fun sanitizeArray(value: JSONArray, secrets: List<String>) {
        for (index in 0 until value.length()) {
            when (val child = value.opt(index)) {
                is JSONObject -> sanitizeObject(child, secrets)
                is JSONArray -> sanitizeArray(child, secrets)
                is String -> value.put(index, redact(child, secrets))
            }
        }
    }

    private fun redact(value: String, secrets: List<String>): String {
        var result = value
        secrets.asSequence().filter(String::isNotBlank).forEach { secret ->
            result = result.replace(secret, "[REDACTED]")
        }
        return result
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                val value = optString(index).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    private fun extractDocument(output: String): JSONObject? {
        var start = output.indexOf('{')
        while (start >= 0) {
            val end = matchingObjectEnd(output, start)
            if (end > start) {
                val parsed = runCatching {
                    JSONObject(output.substring(start, end + 1))
                }.getOrNull()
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
                if (escaped) escaped = false
                else when (char) {
                    '\\' -> escaped = true
                    '"' -> inString = false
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
