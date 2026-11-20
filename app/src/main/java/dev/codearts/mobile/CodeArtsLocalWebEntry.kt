package dev.codearts.mobile

/**
 * Loopback origin served directly by the official CodeArts CLI Web management page.
 * The APK does not replace or intercept the CLI's root page or static UI assets.
 */
internal object CodeArtsLocalWebEntry {
    const val BIND_HOST = "127.0.0.1"
    const val PORT = 4097
    const val ENABLE_MDNS = false
    const val HOME_URL = "http://127.0.0.1:4097/"

    fun isLocalService(scheme: String, host: String, port: Int): Boolean =
        scheme.equals("http", ignoreCase = true) &&
            (host.equals(BIND_HOST, ignoreCase = true) || host.equals("localhost", ignoreCase = true)) &&
            port == PORT
}
