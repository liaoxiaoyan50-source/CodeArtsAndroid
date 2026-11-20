package dev.codearts.mobile

/**
 * Navigation policy for the official Huawei Cloud CodeArts WorkWeb.
 *
 * The cloud WorkWeb and the local CodeArts CLI server are separate services.
 * Only HTTPS pages on Huawei-owned domains stay in the app WebView.
 */
internal object OfficialWorkWebPolicy {
    const val HOME_URL = "https://devcloud.cn-north-4.huaweicloud.com/chat/home"

    fun shouldKeepInWebView(scheme: String, host: String): Boolean {
        if (!scheme.equals("https", ignoreCase = true)) return false
        val normalizedHost = host.trim().trimEnd('.').lowercase()
        if (normalizedHost.isEmpty()) return false

        return normalizedHost == "huaweicloud.com" ||
            normalizedHost.endsWith(".huaweicloud.com") ||
            normalizedHost == "huawei.com" ||
            normalizedHost.endsWith(".huawei.com")
    }
}
