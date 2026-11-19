package dev.codearts.mobile

/** Credentials required by the official CodeArts CLI. Never include values in logs. */
data class CodeArtsCredentials(val accessKey: String, val secretKey: String) {
    fun toEnvironment(): Map<String, String> = mapOf(
        "CODEARTS_CLI_AK" to accessKey,
        "CODEARTS_CLI_SK" to secretKey,
    )

    companion object {
        fun create(accessKey: String, secretKey: String): CodeArtsCredentials? {
            val ak = accessKey.trim()
            if (ak.isBlank() || secretKey.isBlank()) return null
            return CodeArtsCredentials(ak, secretKey)
        }
    }
}
