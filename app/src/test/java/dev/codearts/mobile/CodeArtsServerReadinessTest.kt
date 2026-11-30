package dev.codearts.mobile

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsServerReadinessTest {
    @Test fun tcpPreflightDetectsListeningLoopbackPortWithoutHttpHandshake() {
        withServer(requireAuthentication = true) { url, port ->
            assertTrue(CodeArtsServerReadiness.isPortListening(url, expectedPort = port))
            assertFalse(CodeArtsServerReadiness.isPortListening(url, expectedPort = if (port == 65535) port - 1 else port + 1))
        }
    }

    @Test fun tcpPreflightRejectsNonLoopbackAndNonHttpUrls() {
        assertFalse(CodeArtsServerReadiness.isPortListening("https://example.com:4097/", expectedPort = 4097))
        assertFalse(CodeArtsServerReadiness.isPortListening("http://192.168.1.2:4097/", expectedPort = 4097))
    }

    @Test fun acceptsOnlyTheLoopbackServerThatChallengesAndAcceptsTheAppCredentials() {
        withServer(requireAuthentication = true) { url, port ->
            assertTrue(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "mobile-user",
                    password = "mobile-password",
                    expectedPort = port,
                ),
            )
        }
    }

    @Test fun rejectsAServiceThatDoesNotRequireTheAppBasicAuthCredentials() {
        withServer(requireAuthentication = false) { url, port ->
            assertFalse(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "mobile-user",
                    password = "mobile-password",
                    expectedPort = port,
                ),
            )
        }
    }

    @Test fun rejectsWrongCredentialsEvenWhenAnotherServerIsListening() {
        withServer(requireAuthentication = true) { url, port ->
            assertFalse(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "wrong-user",
                    password = "wrong-password",
                    expectedPort = port,
                ),
            )
        }
    }

    @Test fun rejectsAnAuthenticatedNonHtmlApiResponseAsTheWebEntry() {
        withServer(requireAuthentication = true, contentType = "application/json") { url, port ->
            assertFalse(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "mobile-user",
                    password = "mobile-password",
                    expectedPort = port,
                ),
            )
        }
    }

    @Test fun rejectsAValidCodeArtsLikeServerWhenItsPortIsNotTheExpectedPort() {
        withServer(requireAuthentication = true) { url, port ->
            assertFalse(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "mobile-user",
                    password = "mobile-password",
                    expectedPort = if (port == 65535) port - 1 else port + 1,
                ),
            )
        }
    }

    @Test fun rejectsNonLoopbackUrlsBeforeOpeningAConnection() {
        assertFalse(
            CodeArtsServerReadiness.isReady(
                url = "https://example.com/",
                username = "mobile-user",
                password = "mobile-password",
            ),
        )
    }

    private fun withServer(
        requireAuthentication: Boolean,
        contentType: String = "text/html; charset=utf-8",
        block: (String, Int) -> Unit,
    ) {
        FakeHttpServer(requireAuthentication, contentType).use { server ->
            block("http://127.0.0.1:${server.port}/", server.port)
        }
    }

    private class FakeHttpServer(
        private val requireAuthentication: Boolean,
        private val contentType: String,
    ) : AutoCloseable {
        private val expectedAuthorization = "Basic " + Base64.getEncoder().encodeToString(
            "mobile-user:mobile-password".toByteArray(Charsets.UTF_8),
        )
        private val running = AtomicBoolean(true)
        private val serverSocket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port: Int = serverSocket.localPort
        private val worker = Thread(::serve).apply {
            name = "codearts-readiness-test-server"
            isDaemon = true
            start()
        }

        private fun serve() {
            while (running.get()) {
                val client = try {
                    serverSocket.accept()
                } catch (_: IOException) {
                    return
                }
                try {
                    client.use(::respond)
                } catch (_: Exception) {
                    // A disconnected test client must not keep the fake server alive.
                }
            }
        }

        private fun respond(socket: Socket) {
            val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            var authorization: String? = null
            var line = reader.readLine()
            while (!line.isNullOrEmpty()) {
                val separator = line.indexOf(':')
                if (separator > 0 && line.substring(0, separator).equals("Authorization", ignoreCase = true)) {
                    authorization = line.substring(separator + 1).trim()
                }
                line = reader.readLine()
            }

            val unauthorized = requireAuthentication && authorization != expectedAuthorization
            val body = if (unauthorized) {
                ByteArray(0)
            } else {
                "<!doctype html><html><body>CodeArts</body></html>".toByteArray(Charsets.UTF_8)
            }
            val response = buildString {
                if (unauthorized) {
                    append("HTTP/1.1 401 Unauthorized\r\n")
                    append("WWW-Authenticate: Basic realm=\"CodeArts\"\r\n")
                } else {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $contentType\r\n")
                }
                append("Content-Length: ${body.size}\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.ISO_8859_1)
            socket.getOutputStream().apply {
                write(response)
                write(body)
                flush()
            }
        }

        override fun close() {
            running.set(false)
            serverSocket.close()
            worker.join(1_000)
        }
    }
}
