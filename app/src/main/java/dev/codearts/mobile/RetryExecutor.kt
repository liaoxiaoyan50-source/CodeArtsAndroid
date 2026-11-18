package dev.codearts.mobile

import java.io.IOException

/**
 * Retries transient I/O failures with bounded exponential backoff.
 * Non-I/O failures (for example, invalid archive metadata) fail immediately.
 */
internal object RetryExecutor {
    fun <T> run(
        maxAttempts: Int = 4,
        delayMillis: (failedAttempt: Int) -> Long = { failedAttempt ->
            1_000L shl (failedAttempt - 1).coerceIn(0, 5)
        },
        sleep: (Long) -> Unit = Thread::sleep,
        operation: (attempt: Int) -> T,
    ): T {
        require(maxAttempts >= 1) { "maxAttempts must be positive" }
        var lastError: IOException? = null
        for (attempt in 1..maxAttempts) {
            try {
                return operation(attempt)
            } catch (error: IOException) {
                lastError = error
                if (attempt == maxAttempts) break
                sleep(delayMillis(attempt))
            }
        }
        throw IOException("Operation failed after $maxAttempts attempts", lastError)
    }
}
