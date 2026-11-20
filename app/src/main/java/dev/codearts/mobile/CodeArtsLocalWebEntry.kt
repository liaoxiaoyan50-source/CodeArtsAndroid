package dev.codearts.mobile

/**
 * Loopback origin used by the APK-owned CodeArts workbench shell and local CLI API.
 * Only the app's exact static shell assets are intercepted; API/SSE/PTY routes
 * are left to the running CodeArts CLI server.
 */
internal object CodeArtsLocalWebEntry {
    const val BIND_HOST = "127.0.0.1"
    const val PORT = 4096
    const val ENABLE_MDNS = false
    const val HOME_URL = "http://127.0.0.1:4096/"

    fun isLocalService(scheme: String, host: String, port: Int): Boolean =
        scheme.equals("http", ignoreCase = true) &&
            (host.equals(BIND_HOST, ignoreCase = true) || host.equals("localhost", ignoreCase = true)) &&
            port == PORT
}
