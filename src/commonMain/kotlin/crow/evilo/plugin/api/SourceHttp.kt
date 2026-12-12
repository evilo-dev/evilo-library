package crow.evilo.plugin.api

import kotlinx.serialization.Serializable

@Serializable
data class SourceRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val accessRequirementId: String? = null,
)

@Serializable
data class SourceResponse(
    val url: String,
    val statusCode: Int,
    val headers: Map<String, String>,
    val body: String,
) {
    /**
     * No response was received at all: [statusCode] is [TRANSPORT_FAILURE_STATUS] and
     * [headers] and [body] are empty. Only delivered when this plugin declares
     * [HOST_TRANSPORT_FAILURE_CAPABILITY] and the host advertises it.
     */
    val isTransportFailure: Boolean get() = statusCode == TRANSPORT_FAILURE_STATUS

    companion object {
        /** Reserved status for a failed exchange; never a provider status. */
        const val TRANSPORT_FAILURE_STATUS = 0
    }
}

fun interface SourceHttpClient {
    suspend fun execute(source: SourceMetadata, request: SourceRequest): SourceResponse
}
