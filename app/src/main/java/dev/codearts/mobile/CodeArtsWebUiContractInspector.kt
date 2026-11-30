package dev.codearts.mobile

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Base64

internal data class CodeArtsWebUiInventory(
    val scriptPaths: List<String>,
    val apiPaths: List<String>,
    val protocol: CodeArtsWebUiContractInspector.Protocol,
)

/**
 * Inspects the Web UI shipped by the installed CLI without modifying or retaining
 * its HTML/JavaScript. Only same-origin script resources are fetched; the report
 * contains asset paths and API route literals, never source code or credentials.
 */
internal object CodeArtsWebUiContractInspector {
    enum class Protocol {
        V1,
        V2,
        MIXED,
        UNKNOWN,
    }

    private const val MAX_HTML_BYTES = 2 * 1024 * 1024
    private const val MAX_SCRIPT_BYTES = 8 * 1024 * 1024
    private const val MAX_TOTAL_SCRIPT_BYTES = 24 * 1024 * 1024
    private const val MAX_SCRIPT_ASSETS = 24
    private const val CONNECT_TIMEOUT_MILLIS = 3_000
    private const val READ_TIMEOUT_MILLIS = 5_000

    private val scriptTag = Regex("""<script\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val linkTag = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val attribute = Regex(
        """([a-zA-Z_:][a-zA-Z0-9_:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
    )
    private val doubleQuotedString = Regex("\"([^\"]{1,240})\"")
    private val singleQuotedString = Regex("'([^']{1,240})'")
    private val templateLiteral = Regex("`([^`]{1,240})`")

    private val apiRoots = setOf(
        "session", "event", "agent", "provider", "permission", "command",
        "config", "file", "find", "pty", "project", "vcs", "auth", "worktree",
        "mcp", "skill", "experimental", "tui",
    )

    fun extractScriptPaths(html: String, pageUrl: String): List<String> {
        val page = runCatching { URI(pageUrl) }.getOrNull() ?: return emptyList()
        if (!isHttpOrigin(page)) return emptyList()

        val references = linkedSetOf<String>()
        scriptTag.findAll(html).forEach { match ->
            val attrs = parseAttributes(match.value)
            attrs["src"]?.let { addSameOriginPath(references, it, page) }
        }
        linkTag.findAll(html).forEach { match ->
            val attrs = parseAttributes(match.value)
            val rel = attrs["rel"].orEmpty().lowercase().split(Regex("""\s+"""))
            val isScriptPreload = "modulepreload" in rel ||
                ("preload" in rel && attrs["as"].equals("script", ignoreCase = true))
            if (isScriptPreload) {
                attrs["href"]?.let { addSameOriginPath(references, it, page) }
            }
        }
        return references.sorted()
    }

    fun inspectSources(
        pageUrl: String,
        html: String,
        javascriptSources: Map<String, String>,
    ): CodeArtsWebUiInventory {
        val scripts = extractScriptPaths(html, pageUrl)
        val routes = linkedSetOf<String>()
        scripts.forEach { scriptPath ->
            val source = javascriptSources[scriptPath] ?: return@forEach
            listOf(doubleQuotedString, singleQuotedString, templateLiteral).forEach { pattern ->
                pattern.findAll(source).forEach { match ->
                    normalizeApiPath(match.groupValues[1])?.let(routes::add)
                }
            }
        }

        val apiPaths = routes.sorted()
        val v2 = apiPaths.any { it.startsWith("/api/") }
        val v1 = apiPaths.any { !it.startsWith("/api/") }
        val protocol = when {
            v1 && v2 -> Protocol.MIXED
            v2 -> Protocol.V2
            v1 -> Protocol.V1
            else -> Protocol.UNKNOWN
        }
        return CodeArtsWebUiInventory(scripts, apiPaths, protocol)
    }

    fun formatReport(inventory: CodeArtsWebUiInventory): String = buildString {
        appendLine("Original CodeArts Web UI API inventory")
        appendLine("Observed protocol hints in root-declared JavaScript: ${inventory.protocol}")
        appendLine("JavaScript entry points: ${inventory.scriptPaths.size}")
        inventory.scriptPaths.forEach { appendLine("JS: $it") }
        appendLine("Recognized API route literals: ${inventory.apiPaths.size}")
        inventory.apiPaths.forEach { appendLine("API: $it") }
        appendLine("Note: dynamically imported JavaScript chunks may not be included.")
        appendLine("Source code, response bodies and credentials are not retained.")
    }

    /**
     * Fetch the exact page and its declared JS entry points from the fixed
     * loopback CodeArts origin. Redirects are disabled so Basic Auth cannot be
     * forwarded to a different host.
     */
    fun inspect(username: String, password: String): CodeArtsWebUiInventory {
        require(username.isNotBlank() && password.isNotBlank()) {
            "CodeArts local Web credentials are required"
        }
        val pageUrl = CodeArtsLocalWebEntry.HOME_URL
        val page = fetch(pageUrl, username, password, MAX_HTML_BYTES)
        val html = page.toString(Charsets.UTF_8)
        val scripts = extractScriptPaths(html, pageUrl).take(MAX_SCRIPT_ASSETS)
        var totalBytes = 0
        val sources = linkedMapOf<String, String>()
        scripts.forEach { path ->
            if (totalBytes >= MAX_TOTAL_SCRIPT_BYTES) return@forEach
            val remaining = MAX_TOTAL_SCRIPT_BYTES - totalBytes
            val bytes = runCatching {
                fetch(resolveAssetUrl(pageUrl, path), username, password, minOf(MAX_SCRIPT_BYTES, remaining))
            }.getOrNull() ?: return@forEach
            totalBytes += bytes.size
            sources[path] = bytes.toString(Charsets.UTF_8)
        }
        return inspectSources(pageUrl, html, sources)
    }

    private fun fetch(url: String, username: String, password: String, maxBytes: Int): ByteArray {
        val target = URI(url)
        val page = URI(CodeArtsLocalWebEntry.HOME_URL)
        require(isSameOrigin(target, page)) { "Web UI resource is outside the CodeArts loopback origin" }

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MILLIS
            readTimeout = READ_TIMEOUT_MILLIS
            instanceFollowRedirects = false
            setRequestProperty(
                "Authorization",
                "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8)),
            )
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val status = connection.responseCode
            require(status == HttpURLConnection.HTTP_OK) { "CodeArts Web UI resource returned HTTP $status" }
            val length = connection.contentLengthLong
            require(length < 0 || length <= maxBytes) { "CodeArts Web UI resource exceeds the inspection limit" }
            return connection.inputStream.use { input ->
                val output = ByteArrayOutputStream(minOf(maxBytes, length.coerceAtLeast(0).toInt()))
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= maxBytes) {
                        "CodeArts Web UI resource exceeds the inspection limit"
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseAttributes(tag: String): Map<String, String> =
        attribute.findAll(tag).associate { match ->
            val value = match.groups.drop(2).firstNotNullOfOrNull { it?.value }.orEmpty()
            match.groupValues[1].lowercase() to value
        }

    private fun addSameOriginPath(result: MutableSet<String>, reference: String, page: URI) {
        val resolved = runCatching { page.resolve(reference.trim()) }.getOrNull() ?: return
        if (!isSameOrigin(resolved, page)) return
        val path = resolved.normalize().rawPath.orEmpty()
        if (!path.startsWith("/") || path.contains('\\') ||
            path.contains("%2f", ignoreCase = true) ||
            path.contains("%5c", ignoreCase = true) ||
            path.contains("%2e", ignoreCase = true)
        ) return
        if (!path.endsWith(".js", ignoreCase = true) && !path.endsWith(".mjs", ignoreCase = true)) return
        result += path
    }

    private fun resolveAssetUrl(pageUrl: String, path: String): String =
        URI(pageUrl).resolve(path).toString()

    private fun isSameOrigin(candidate: URI, expected: URI): Boolean =
        isHttpOrigin(candidate) &&
            candidate.scheme.equals(expected.scheme, ignoreCase = true) &&
            candidate.host.equals(expected.host, ignoreCase = true) &&
            effectivePort(candidate) == effectivePort(expected) &&
            candidate.rawUserInfo == null

    private fun isHttpOrigin(uri: URI): Boolean =
        (uri.scheme?.equals("http", ignoreCase = true) == true ||
            uri.scheme?.equals("https", ignoreCase = true) == true) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null

    private fun effectivePort(uri: URI): Int =
        if (uri.port >= 0) uri.port else if (uri.scheme.equals("https", ignoreCase = true)) 443 else 80

    private fun normalizeApiPath(raw: String): String? {
        val value = raw.replace("\\/", "/").trim()
        if (!value.startsWith("/") || value.startsWith("//") || value.contains('\\')) return null
        val path = value.substringBefore('?').substringBefore('#').trimEnd('/').ifEmpty { "/" }
        val root = path.removePrefix("/").substringBefore('/').substringBefore('?')
        val apiRoot = if (root == "api") {
            path.removePrefix("/api/").substringBefore('/').substringBefore('?')
        } else {
            root
        }
        if (apiRoot !in apiRoots) return null
        return path
    }
}
