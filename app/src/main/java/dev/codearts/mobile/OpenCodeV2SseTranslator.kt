package dev.codearts.mobile

import org.json.JSONObject

internal sealed interface OpenCodeV2SseTranslation {
    data class Frame(val value: String) : OpenCodeV2SseTranslation
    data object Ignored : OpenCodeV2SseTranslation
    data class Rejected(val statusCode: Int, val reason: String) : OpenCodeV2SseTranslation
}

/**
 * Converts one complete CodeArts V1 SSE frame into the V2 event envelope.
 *
 * The legacy endpoint sends { id, type, properties }. It does not expose the
 * durable sequence envelope required by V2 durable events. Only explicitly
 * verified V2 ephemeral event types are forwarded; durable/unknown types fail
 * closed rather than being emitted with fabricated sequence metadata.
 */
internal object OpenCodeV2SseTranslator {
    private val supportedEphemeralTypes = setOf(
        "server.connected",
        "global.disposed",
        "location.shutdown",
        "session.usage.updated",
        "session.status",
        "session.idle",
        "vcs.branch.updated",
        "mcp.status.changed",
        "mcp.resources.changed",
        "experimental.mcp.event",
    )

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
        val id = v1.optString("id").takeIf { it.startsWith("evt_") && it.length > 4 }
            ?: return rejected(502, "CodeArts V1 SSE event is missing a valid event ID")
        val originalType = v1.optString("type").takeIf(String::isNotBlank)
            ?: return rejected(502, "CodeArts V1 SSE event is missing its type")
        if (originalType == "server.heartbeat") {
            return OpenCodeV2SseTranslation.Frame(": heartbeat\\n\\n")
        }
        val type = when (originalType) {
            "server.instance.disposed" -> "global.disposed"
            else -> originalType
        }

        if (type !in supportedEphemeralTypes) {
            return rejected(
                501,
                "V2 event $type cannot be emitted safely because the V1 SSE stream omits durable sequence metadata",
            )
        }

        val properties = if (originalType == "server.instance.disposed") {
            JSONObject()
        } else {
            v1.optJSONObject("properties")
                ?: return rejected(502, "CodeArts V1 SSE event properties must be a JSON object")
        }

        val event = JSONObject()
            .put("id", id)
            .put("created", receivedAtMillis)
            .put("type", type)
            .put("data", JSONObject(properties.toString()))
        return OpenCodeV2SseTranslation.Frame("data: ${event}\n\n")
    }

    private fun rejected(statusCode: Int, reason: String) =
        OpenCodeV2SseTranslation.Rejected(statusCode, reason)
}
