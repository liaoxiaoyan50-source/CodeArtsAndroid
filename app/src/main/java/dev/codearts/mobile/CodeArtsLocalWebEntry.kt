package dev.codearts.mobile

/**
 * Only the loopback CodeArts server is embedded in the APK WebView.
 * The local CLI owns the web-management UI; Android does not substitute
 * a branded dashboard, terminal, or cloud WorkWeb page.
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
