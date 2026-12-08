package dev.codearts.mobile

/**
 * Loopback origin shown in the WebView.
 *
 * The original CodeArts CLI page is still served by the official CLI on 4097,
 * but the WebView talks to the V2 compatibility bridge on 4098 so the bundled
 * UI selects its V2 client and every browser-side /api call is translated to
 * the CLI's V1 API. The CLI port itself is never exposed to the WebView.
 */
internal object CodeArtsLocalWebEntry {
    const val BIND_HOST = "127.0.0.1"
    const val PORT = 4097
    const val COMPAT_PORT = CodeArtsV2BridgeServer.COMPAT_PORT
    const val ENABLE_MDNS = false
    const val HOME_URL = "http://127.0.0.1:4098/"

    fun isLocalService(scheme: String, host: String, port: Int): Boolean =
        scheme.equals("http", ignoreCase = true) &&
            (host.equals(BIND_HOST, ignoreCase = true) || host.equals("localhost", ignoreCase = true)) &&
            (port == PORT || port == COMPAT_PORT)
}