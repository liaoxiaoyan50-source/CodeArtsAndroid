package dev.codearts.mobile

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RetryExecutorTest {
    @Test fun retriesTransientIoFailureAndReturnsSuccessfulResult() {
        var calls = 0
        val delays = mutableListOf<Long>()

        val result = RetryExecutor.run(
            maxAttempts = 4,
            delayMillis = { it * 100L },
            sleep = { delays += it },
        ) {
            calls++
            if (calls < 3) throw IOException("connection aborted")
            "download complete"
        }

        assertEquals("download complete", result)
        assertEquals(3, calls)
        assertEquals(listOf(100L, 200L), delays)
    }

    @Test fun stopsAfterConfiguredAttempts() {
        var calls = 0

        val error = assertThrows(IOException::class.java) {
            RetryExecutor.run(
                maxAttempts = 3,
                delayMillis = { 0L },
                sleep = {},
            ) {
                calls++
                throw IOException("connection aborted")
            }
        }

        assertEquals(3, calls)
        assertEquals("Operation failed after 3 attempts", error.message)
    }

    @Test fun doesNotRetryNonIoFailures() {
        var calls = 0

        assertThrows(IllegalArgumentException::class.java) {
            RetryExecutor.run(
                maxAttempts = 4,
                delayMillis = { 0L },
                sleep = {},
            ) {
                calls++
                throw IllegalArgumentException("invalid archive")
            }
        }

        assertEquals(1, calls)
    }
}
