package dev.codearts.mobile

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loopback HTTP bridge that lets the original CodeArts Web UI run in OpenCode
 * V2 mode:
 *
 *  - `/api/health` advertises a numeric pid, so the bundled UI selects its V2
 *    client instead of the V1 client triggered by `/global/health`.
 *  - everything under `/api/` is translated by [OpenCodeV2Dispatcher] and sent
 *    to the authenticated CodeArts V1 CLI on 127.0.0.1:4097.
 *  - every other request (the page itself, assets, fonts) is proxied byte-for-byte
 *    from the CLI, except that the root HTML gets a tiny localStorage seed so the
 *    desktop-style UI opens the current workspace project.
 *
 * The server deliberately stays on loopback and never exposes the CLI
 * credentials to the browser.
 */
internal class CodeArtsV2BridgeServer(
    private val port: Int = COMPAT_PORT,
    private val upstreamPort: Int = 4097,
    private val workspaceDirectory: String,
    private val pid: Long,
    private val version: String = "26.11.33",
    private val credentials: () -> Pair<String, String>?,
) {
    private val serverSocket = ServerSocket()
    private val workers = Executors.newCachedThreadPool()
    private val running = AtomicBoolean(false)
    private val environment = OpenCodeV2LocalEnvironment(pid, version, workspaceDirectory)

    fun start() {
        if (running.getAndSet(true)) return
        serverSocket.reuseAddress = true
        serverSocket.bind(InetSocketAddress(BIND_HOST, port))
        workers.execute { acceptLoop() }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { serverSocket.close() }
        workers.shutdownNow()
    }

    private fun acceptLoop() {
        while (running.get()) {
            val client = try {
                serverSocket.accept()
            } catch (_: IOException) {
                if (running.get()) continue else break
            }
            workers.execute { runCatching { handle(client) } }
        }
    }

    private fun handle(client: Socket) {
        client.use { socket ->
            socket.soTimeout = REQUEST_TIMEOUT_MILLIS
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]

            val headers = mutableListOf<Pair<String, String>>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers += line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
                }
            }
            val contentLength = headers.firstOrNull { it.first == "content-length" }
                ?.second?.toLongOrNull()?.coerceAtMost(MAX_BODY_BYTES) ?: 0L
            val body = if (contentLength > 0) readFully(input, contentLength.toInt()) else ByteArray(0)

            val queryIndex = target.indexOf('?')
            val rawPath = if (queryIndex >= 0) target.substring(0, queryIndex) else target
            val rawQuery = if (queryIndex >= 0) target.substring(queryIndex + 1) else ""
            val query = parseQuery(rawQuery)

            when {
                rawPath == "/api/health" -> sendJson(output, 200, healthJson())
                rawPath == "/global/health" -> sendJson(output, 404, """{"error":"not_found"}""")
                rawPath.startsWith("/api/") -> handleApi(output, method, rawPath, query, body)
                else -> proxy(output, method, target, headers, body)
            }
        }
    }

    private fun healthJson(): String =
        JSONObject()
            .put("pid", pid)
            .put("healthy", true)
            .put("version", version)
            .toString()

    private fun handleApi(
        output: BufferedOutputStream,
        method: String,
        path: String,
        query: Map<String, String>,
        body: ByteArray,
    ) {
        val request = OpenCodeV2Request(
            method = method,
            path = path,
            query = query,
            body = body.takeIf { it.isNotEmpty() }?.toString(StandardCharsets.UTF_8),
        )
        when (val result = OpenCodeV2Dispatcher.dispatch(request, transport, environment)) {
            is OpenCodeV2DispatchResult.Completed ->
                sendJson(output, result.statusCode, result.body, result.contentType)
            is OpenCodeV2DispatchResult.Rejected ->
                sendJson(
                    output,
                    result.statusCode,
                    JSONObject().put("error", result.reason).toString(),
                )
            is OpenCodeV2DispatchResult.Stream ->
                streamEvents(output, result.request)
        }
    }

    private val transport = CodeArtsV1Transport { request ->
        val connection = openConnection(request.method, pathWithQuery(request.path, request.query))
        request.body?.let { payload ->
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { stream ->
                stream.write(payload.toByteArray(StandardCharsets.UTF_8))
            }
        }
        val status = connection.responseCode
        val stream = if (status >= 400) connection.errorStream else connection.inputStream
        val text = stream?.use { it.readBytes().toString(StandardCharsets.UTF_8) }.orEmpty()
        CodeArtsV1Response(status, text, connection.contentType)
    }

    private fun streamEvents(output: BufferedOutputStream, request: CodeArtsV1Request) {
        val connection = try {
            openConnection("GET", pathWithQuery(request.path, request.query))
        } catch (error: IOException) {
            sendJson(output, 502, JSONObject().put("error", "Event upstream failed: ${error.message}").toString())
            return
        }
        connection.readTimeout = 0
        val status = try {
            connection.responseCode
        } catch (error: IOException) {
            sendJson(output, 502, JSONObject().put("error", "Event upstream failed: ${error.message}").toString())
            return
        }
        if (status != 200) {
            sendJson(output, 502, JSONObject().put("error", "CodeArts CLI answered HTTP $status for /event").toString())
            return
        }

        output.write(
            (
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: text/event-stream\r\n" +
                    "Cache-Control: no-cache, no-transform\r\n" +
                    "X-Accel-Buffering: no\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(StandardCharsets.US_ASCII),
        )
        output.flush()

        val buffer = OpenCodeV2SseFrameBuffer()
        val reader = connection.inputStream.bufferedReader(StandardCharsets.UTF_8)
        val chars = CharArray(4096)
        try {
            while (running.get()) {
                val count = reader.read(chars)
                if (count < 0) break
                val frames = buffer.append(String(chars, 0, count), System.currentTimeMillis())
                for (frame in frames) {
                    when (frame) {
                        is OpenCodeV2SseTranslation.Frame -> {
                            output.write(frame.value.toByteArray(StandardCharsets.UTF_8))
                            output.flush()
                        }
                        is OpenCodeV2SseTranslation.Rejected -> {
                            output.write(": adapter-drop ${frame.reason}\n\n".toByteArray(StandardCharsets.UTF_8))
                            output.flush()
                        }
                        OpenCodeV2SseTranslation.Ignored -> Unit
                    }
                }
            }
        } catch (_: IOException) {
            // Client closed the WebView or the CLI stopped; either way the SSE
            // connection is over.
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private fun proxy(
        output: BufferedOutputStream,
        method: String,
        target: String,
        headers: List<Pair<String, String>>,
        body: ByteArray,
    ) {
        val connection = try {
            openConnection(method, target)
        } catch (error: IOException) {
            sendJson(output, 502, JSONObject().put("error", "CLI proxy failed: ${error.message}").toString())
            return
        }
        if (body.isNotEmpty() && method !in setOf("GET", "HEAD")) {
            connection.doOutput = true
            headers.firstOrNull { it.first == "content-type" }?.let {
                connection.setRequestProperty("Content-Type", it.second)
            }
            connection.outputStream.use { it.write(body) }
        }

        val status = try {
            connection.responseCode
        } catch (error: IOException) {
            sendJson(output, 502, JSONObject().put("error", "CLI proxy failed: ${error.message}").toString())
            return
        }
        val stream = if (status >= 400) connection.errorStream else connection.inputStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        val contentType = connection.contentType ?: "application/octet-stream"

        val payload = if (
            status == 200 &&
            method == "GET" &&
            target == "/" &&
            contentType.contains("text/html", ignoreCase = true)
        ) {
            injectWorkspaceSeed(bytes.toString(StandardCharsets.UTF_8))
                .toByteArray(StandardCharsets.UTF_8)
        } else {
            bytes
        }

        output.write(
            (
                "HTTP/1.1 $status ${reasonPhrase(status)}\r\n" +
                    "Content-Type: $contentType\r\n" +
                    "Content-Length: ${payload.size}\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(StandardCharsets.US_ASCII),
        )
        if (method != "HEAD") output.write(payload)
        output.flush()
    }

    /**
     * Seeds the desktop-style V2 home screen with the current workspace. The
     * hosted bundle stores its local project registry under this key; without
     * an entry the home screen shows an empty "Add project" state even though
     * the CLI already lists sessions.
     */
    internal fun injectWorkspaceSeed(html: String): String {
        val workspace = JSONObject.quote(workspaceDirectory)
        val script = """
            <script>(function(){try{
            var k='opencode.global.dat:server';
            var stored=localStorage.getItem(k);
            var state=stored?JSON.parse(stored):{};
            state.list=state.list||[];state.projects=state.projects||{};
            state.lastProject=state.lastProject||{};state.recentlyClosed=state.recentlyClosed||{};
            var projects=state.projects.local=state.projects.local||[];
            var workspace=$workspace;
            if(!projects.some(function(p){return p&&p.worktree===workspace;})){projects.unshift({worktree:workspace});}
            state.lastProject.local=workspace;
            localStorage.setItem(k,JSON.stringify(state));
            var d='opencode.settings.dat:defaultServerUrl';
            if(!localStorage.getItem(d)){localStorage.setItem(d,JSON.stringify('local'));}
            }catch(e){}})();</script>
        """.trimIndent()

        val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
            ?: return script + html
        val insertAt = head.range.last + 1
        return html.substring(0, insertAt) + script + html.substring(insertAt)
    }

    private fun openConnection(method: String, pathAndQuery: String): HttpURLConnection {
        val url = URL("http://$BIND_HOST:$upstreamPort$pathAndQuery")
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        connection.connectTimeout = CONNECT_TIMEOUT_MILLIS
        connection.readTimeout = READ_TIMEOUT_MILLIS
        connection.setRequestProperty("Accept", "*/*")
        credentials()?.let { (username, password) ->
            connection.setRequestProperty(
                "Authorization",
                CodeArtsV1BasicAuth.header(username, password),
            )
        }
        return connection
    }

    private fun pathWithQuery(path: String, query: Map<String, String>): String {
        if (query.isEmpty()) return path
        val encoded = query.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8").replace("+", "%20") +
                "=" +
                URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        }
        return "$path?$encoded"
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, String>()
        raw.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val equals = pair.indexOf('=')
            val key = if (equals >= 0) pair.substring(0, equals) else pair
            val value = if (equals >= 0) pair.substring(equals + 1) else ""
            result[URLDecoder.decode(key, "UTF-8")] =
                URLDecoder.decode(value, "UTF-8")
        }
        return result
    }

    private fun sendJson(
        output: BufferedOutputStream,
        status: Int,
        body: String,
        contentType: String = "application/json",
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        output.write(
            (
                "HTTP/1.1 $status ${reasonPhrase(status)}\r\n" +
                    "Content-Type: $contentType; charset=utf-8\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(StandardCharsets.US_ASCII),
        )
        output.write(bytes)
        output.flush()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val value = input.read()
            if (value < 0) return if (buffer.size() == 0) null else String(buffer.toByteArray(), StandardCharsets.US_ASCII)
            if (value == '\n'.code) {
                val bytes = buffer.toByteArray()
                val length = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, length, StandardCharsets.US_ASCII)
            }
            buffer.write(value)
            if (buffer.size() > MAX_HEADER_BYTES) throw IOException("HTTP header too large")
        }
    }

    private fun readFully(input: InputStream, length: Int): ByteArray {
        val result = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = input.read(result, offset, length - offset)
            if (count < 0) break
            offset += count
        }
        return if (offset == length) result else result.copyOf(offset)
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        500 -> "Internal Server Error"
        501 -> "Not Implemented"
        502 -> "Bad Gateway"
        else -> "OK"
    }

    companion object {
        const val BIND_HOST = "127.0.0.1"
        const val COMPAT_PORT = 4098
        private const val CONNECT_TIMEOUT_MILLIS = 10_000
        private const val READ_TIMEOUT_MILLIS = 30_000
        private const val REQUEST_TIMEOUT_MILLIS = 30_000
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_BODY_BYTES = 32L * 1024 * 1024
    }
}