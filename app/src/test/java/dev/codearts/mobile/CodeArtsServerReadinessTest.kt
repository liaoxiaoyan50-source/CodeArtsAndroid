package dev.codearts.mobile

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Base64
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsServerReadinessTest {
    @Test fun acceptsOnlyTheLoopbackServerThatChallengesAndAcceptsTheAppCredentials() {
        withServer(requireAuthentication = true) { url ->
            assertTrue(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "mobile-user",
                    password = "mobile-password",
                ),
            )
        }
    }

    @Test fun rejectsAServiceThatDoesNotRequireTheAppBasicAuthCredentials() {
        withServer(requireAuthentication = false) { url ->
            assertFalse(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "mobile-user",
                    password = "mobile-password",
                ),
            )
        }
    }

    @Test fun rejectsWrongCredentialsEvenWhenAnotherServerIsListening() {
        withServer(requireAuthentication = true) { url ->
            assertFalse(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "wrong-user",
                    password = "wrong-password",
                ),
            )
        }
    }

    @Test fun rejectsAAuthenticatedNonHtmlApiResponseAsTheWebEntry() {
        withServer(requireAuthentication = true, contentType = "application/json") { url ->
            assertFalse(
                CodeArtsServerReadiness.isReady(
                    url = url,
                    username = "mobile-user",
                    password = "mobile-password",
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
        block: (String) -> Unit,
    ) {
        val expectedAuthorization = "Basic " + Base64.getEncoder().encodeToString(
            "mobile-user:mobile-password".toByteArray(Charsets.UTF_8),
        )
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val suppliedAuthorization = exchange.requestHeaders.getFirst("Authorization")
            if (requireAuthentication && suppliedAuthorization != expectedAuthorization) {
                exchange.responseHeaders.add("WWW-Authenticate", "Basic realm=\"CodeArts\"")
                exchange.sendResponseHeaders(401, -1)
            } else {
                val body = "<!doctype html><html><body>CodeArts</body></html>".toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", contentType)
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            exchange.close()
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/")
        } finally {
            server.stop(0)
        }
    }
}
