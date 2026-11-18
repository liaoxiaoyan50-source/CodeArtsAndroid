package dev.codearts.mobile

import java.security.SecureRandom
import java.util.Base64

/** Ephemeral credentials used only by the loopback CodeArts server. */
object ServerSession {
    @Volatile var username: String? = null
        private set
    @Volatile var password: String? = null
        private set

    @Synchronized
    fun create(): Pair<String, String> {
        val user = "mobile-${randomToken(12).take(12)}"
        val pass = randomToken(36)
        username = user
        password = pass
        return user to pass
    }

    @Synchronized
    fun clear() {
        username = null
        password = null
    }

    private fun randomToken(size: Int): String {
        val bytes = ByteArray(size).also(SecureRandom()::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
