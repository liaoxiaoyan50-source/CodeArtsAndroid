package dev.codearts.mobile

/**
 * Reassembles the CodeArts V1 SSE byte stream into complete frames before translation.
 *
 * Chunks arrive on arbitrary boundaries, so a trailing partial frame stays buffered.
 * A frame larger than [maxFrameChars] is reported once and the buffer resets: streaming
 * must fail closed instead of growing without bound when the CLI sends malformed data.
 */
internal class OpenCodeV2SseFrameBuffer(
    private val maxFrameChars: Int = DEFAULT_MAX_FRAME_CHARS,
) {
    private val builder = StringBuilder()

    init {
        require(maxFrameChars > 0) { "SSE frame limit must be positive" }
    }

    /** Buffered characters of the not-yet-complete frame. */
    val pendingChars: Int get() = builder.length

    fun append(chunk: String, receivedAtMillis: Long): List<OpenCodeV2SseTranslation> {
        if (chunk.isEmpty()) return emptyList()
        builder.append(chunk)
        val results = mutableListOf<OpenCodeV2SseTranslation>()
        while (true) {
            val boundary = nextBoundary() ?: break
            val frameEnd = boundary.first
            if (frameEnd > maxFrameChars) {
                builder.delete(0, boundary.second)
                results += OpenCodeV2SseTranslation.Rejected(
                    502,
                    "CodeArts V1 SSE frame exceeds $maxFrameChars characters",
                )
                continue
            }
            val frame = builder.substring(0, frameEnd)
            builder.delete(0, boundary.second)
            results += OpenCodeV2SseTranslator.translateFrame(frame, receivedAtMillis)
        }

        if (builder.length > maxFrameChars) {
            builder.setLength(0)
            results += OpenCodeV2SseTranslation.Rejected(
                502,
                "CodeArts V1 SSE frame exceeds $maxFrameChars characters",
            )
        }
        return results
    }

    /** Drops the incomplete tail when the stream closes; no frame is fabricated. */
    fun reset() {
        builder.setLength(0)
    }

    /** Returns the frame end index and the index just past the separator. */
    private fun nextBoundary(): Pair<Int, Int>? {
        val lf = builder.indexOf("\n\n")
        val crlf = builder.indexOf("\r\n\r\n")
        return when {
            lf < 0 && crlf < 0 -> null
            crlf < 0 -> lf to lf + 2
            lf < 0 -> crlf to crlf + 4
            lf < crlf -> lf to lf + 2
            else -> crlf to crlf + 4
        }
    }

    companion object {
        const val DEFAULT_MAX_FRAME_CHARS = 256 * 1024
    }
}
