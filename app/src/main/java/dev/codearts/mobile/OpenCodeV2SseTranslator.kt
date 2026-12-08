package dev.codearts.mobile

import org.json.JSONObject
import java.util.UUID

internal sealed interface OpenCodeV2SseTranslation {
    data class Frame(val value: String) : OpenCodeV2SseTranslation
    data object Ignored : OpenCodeV2SseTranslation
    data class Rejected(val statusCode: Int, val reason: String) : OpenCodeV2SseTranslation
}

/**
 * Converts one complete CodeArts V1 SSE frame into the V2 event envelope.
 *
 * CodeArts V1 sends { type, properties } and usually omits the event ID. The
 * browser-facing V2 envelope requires a non-empty id, so a synthetic
 * evt_ identifier is minted per received frame; it is only used for client-side
 * de-duplication and never claims durable sequence semantics.
 */
internal object OpenCodeV2SseTranslator {
    fun translateFrame(
        frame: String,
        receivedAtMillis: Long,
    ): OpenCodeV2SseTranslation {
        if (receivedAtMillis < 0) {
            return rejected(400, "Event receive timestamp must be non-negative")
        }

        val dataLines = mutableListOf<String>()
        var hasComment = false
        frame.lineSequence().forEach { line ->
            when {
                line.startsWith("data:") -> {
                    val value = line.removePrefix("data:")
                    dataLines += if (value.startsWith(" ")) value.drop(1) else value
                }
                line.startsWith(":") -> hasComment = true
            }
        }
        if (dataLines.isEmpty()) {
            return if (hasComment || frame.isBlank()) {
                OpenCodeV2SseTranslation.Ignored
            } else {
                rejected(502, "CodeArts V1 SSE frame has no data field")
            }
        }

        val json = dataLines.joinToString("\n")
        val v1 = runCatching { JSONObject(json) }.getOrElse {
            return rejected(502, "CodeArts V1 SSE event payload is not valid JSON")
        }
        val originalType = v1.optString("type").takeIf(String::isNotBlank)
            ?: return rejected(502, "CodeArts V1 SSE event is missing its type")
        if (originalType == "server.heartbeat") {
            return OpenCodeV2SseTranslation.Frame(": heartbeat\n\n")
        }
        val type = when (originalType) {
            "server.instance.disposed" -> "global.disposed"
            else -> originalType
        }

        val id = v1.optString("id").takeIf { it.startsWith("evt_") && it.length > 4 }
            ?: syntheticEventID()

        val properties = if (originalType == "server.instance.disposed") {
            JSONObject()
        } else {
            v1.optJSONObject("properties") ?: JSONObject()
        }

        val event = JSONObject()
            .put("id", id)
            .put("created", receivedAtMillis)
            .put("type", type)
            .put("data", JSONObject(properties.toString()))
        return OpenCodeV2SseTranslation.Frame("data: ${event}\n\n")
    }

    private fun syntheticEventID(): String =
        "evt_" + UUID.randomUUID().toString().replace("-", "")

    private fun rejected(statusCode: Int, reason: String) =
        OpenCodeV2SseTranslation.Rejected(statusCode, reason)
}