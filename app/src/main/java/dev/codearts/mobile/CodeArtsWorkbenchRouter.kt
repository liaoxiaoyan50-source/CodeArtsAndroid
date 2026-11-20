package dev.codearts.mobile

/**
 * The Android app owns only the local workbench shell. Real CLI API calls,
 * SSE streams, PTY/WebSocket endpoints and all other routes pass through to
 * the CodeArts CLI server without rewriting their requests or responses.
 */
internal object CodeArtsWorkbenchRouter {
    private val assets = mapOf(
        "/" to "workbench/index.html",
        "/index.html" to "workbench/index.html",
        "/workbench.css" to "workbench/workbench.css",
        "/workbench.js" to "workbench/workbench.js",
    )

    fun resolve(method: String, scheme: String, host: String, port: Int, path: String): String? {
        if (!method.equals("GET", ignoreCase = true)) return null
        if (!scheme.equals("http", ignoreCase = true)) return null
        if (!host.equals("127.0.0.1", ignoreCase = true) &&
            !host.equals("localhost", ignoreCase = true)
        ) return null
        if (port != CodeArtsLocalWebEntry.PORT) return null
        return assets[path]
    }
}
