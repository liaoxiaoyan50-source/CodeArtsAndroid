package dev.codearts.mobile

import java.io.IOException
import java.util.Base64

/** One authenticated CodeArts V1 call answered by the loopback CLI. */
internal data class CodeArtsV1Response(
    val statusCode: Int,
    val body: String,
    val contentType: String? = null,
)

/**
 * Transport boundary for the compatibility adapter.
 *
 * Implementations own the CodeArts Basic Auth credentials and may only talk to the
 * loopback CLI. Credentials never enter the browser-facing request/response models.
 */
internal fun interface CodeArtsV1Transport {
    /** @throws IOException when the loopback call cannot be completed. */
    fun execute(request: CodeArtsV1Request): CodeArtsV1Response
}

internal sealed interface OpenCodeV2DispatchResult {
    data class Completed(
        val statusCode: Int,
        val body: String,
        val contentType: String = "application/json",
    ) : OpenCodeV2DispatchResult

    /** The caller must open the V1 event stream and translate frames individually. */
    data class Stream(val request: CodeArtsV1Request) : OpenCodeV2DispatchResult

    data class Rejected(val statusCode: Int, val reason: String) : OpenCodeV2DispatchResult
}

/** Immutable facts the browser-facing V2 boundary advertises about this runtime. */
internal data class OpenCodeV2LocalEnvironment(
    val pid: Long,
    val version: String,
    val workspaceDirectory: String,
)

/**
 * Request/response wiring for the V2 boundary.
 *
 * Only routes with both a verified V1 request mapping and a verified V2 response
 * mapping are completed. Everything else is rejected explicitly so the browser
 * never receives a silently reshaped payload.
 */
internal object OpenCodeV2Dispatcher {
    fun dispatch(
        request: OpenCodeV2Request,
        transport: CodeArtsV1Transport,
        environment: OpenCodeV2LocalEnvironment? = null,
    ): OpenCodeV2DispatchResult {
        if (request.method.equals("GET", ignoreCase = true) && environment != null) {
            when (request.path) {
                HEALTH_PATH -> return OpenCodeV2DispatchResult.Completed(
                    200,
                    org.json.JSONObject()
                        .put("pid", environment.pid)
                        .put("healthy", true)
                        .put("version", environment.version)
                        .toString(),
                )

                ACTIVE_SESSIONS_PATH -> return OpenCodeV2DispatchResult.Completed(
                    200,
                    org.json.JSONObject().put("data", org.json.JSONObject()).toString(),
                )
            }
        }

        val forwarded = when (val translation = OpenCodeV2RouteTranslator.translate(request)) {
            is OpenCodeV2Translation.Rejected ->
                return OpenCodeV2DispatchResult.Rejected(translation.statusCode, translation.reason)
            is OpenCodeV2Translation.Forward -> translation.request
        }

        if (request.path == EVENT_PATH) {
            return OpenCodeV2DispatchResult.Stream(forwarded)
        }

        val upstream = try {
            transport.execute(forwarded)
        } catch (error: IOException) {
            return OpenCodeV2DispatchResult.Rejected(
                502,
                "CodeArts CLI loopback request failed: ${error.message ?: error.javaClass.simpleName}",
            )
        }

        if (upstream.statusCode !in 200..299) {
            return OpenCodeV2DispatchResult.Rejected(
                502,
                "CodeArts CLI answered HTTP ${upstream.statusCode} for ${forwarded.method} ${forwarded.path}",
            )
        }

        return when (
            val translated = OpenCodeV2ResponseTranslator.translate(
                method = request.method,
                path = request.path,
                body = upstream.body,
                workspaceDirectory = environment?.workspaceDirectory ?: "/",
            )
        ) {
            is OpenCodeV2ResponseTranslation.Json ->
                OpenCodeV2DispatchResult.Completed(200, translated.body)
            is OpenCodeV2ResponseTranslation.Rejected ->
                OpenCodeV2DispatchResult.Rejected(translated.statusCode, translated.reason)
        }
    }

    private const val EVENT_PATH = "/api/event"
    private const val HEALTH_PATH = "/api/health"
    private const val ACTIVE_SESSIONS_PATH = "/api/session/active"
}

/** Builds the Basic Auth header injected server-side for every V1 call. */
internal object CodeArtsV1BasicAuth {
    fun header(username: String, password: String): String {
        require(username.isNotBlank()) { "CodeArts V1 username is required" }
        require(password.isNotBlank()) { "CodeArts V1 password is required" }
        val token = Base64.getEncoder().encodeToString(
            "$username:$password".toByteArray(Charsets.UTF_8),
        )
        return "Basic $token"
    }
}