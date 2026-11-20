package dev.codearts.mobile

/**
 * Restrict the PTY compatibility response to the exact missing CodeArts endpoint on
 * the app's loopback service. All other WebView requests continue to the real server.
 */
internal object PtyShellApiCompatibility {
    fun shouldIntercept(
        method: String,
        scheme: String,
        host: String,
        port: Int,
        path: String,
    ): Boolean {
        return method.equals("GET", ignoreCase = true) &&
            scheme.equals("http", ignoreCase = true) &&
            (host.equals("127.0.0.1", ignoreCase = true) ||
                host.equals("localhost", ignoreCase = true)) &&
            port == CodeArtsLocalWebEntry.PORT &&
            path == "/pty/shells"
    }
}
