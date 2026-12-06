package app.gagachat.core.network.integrity

import app.gagachat.core.network.config.SupabaseConfig
import app.gagachat.core.network.session.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Wire contract for the `play-integrity` Edge Function.
 *
 * The client only ever forwards an opaque Google token. The ALLOW/DENY verdict
 * is computed server-side against the pinned production certificate, so a
 * hooked client cannot talk its way past the gate.
 */
@Serializable
data class IntegrityChallenge(
    val nonce: String,
    val ttlSeconds: Int = 300,
)

@Serializable
data class IntegrityVerifyRequest(
    val integrityToken: String,
    val nonce: String,
    val feature: String,
)

@Serializable
data class IntegrityVerifyResponse(
    val verdict: String? = null,
    val reason: String? = null,
    val screenCaptureRisk: Boolean = false,
    val error: String? = null,
)

/**
 * A verify response that keeps the HTTP status. `409 NONCE_UNKNOWN_OR_USED`
 * and `400 FEATURE_UNKNOWN` are verdicts, not transport failures, so the
 * repository must be able to tell them apart from a 5xx outage.
 */
data class IntegrityVerifyOutcome(
    val httpStatus: Int,
    val body: IntegrityVerifyResponse?,
)

interface PlayIntegrityApi {
    /** Issues a single-use nonce bound to the signed-in user. */
    suspend fun challenge(): IntegrityChallenge

    /** Forwards the opaque Play Integrity token for server-side evaluation. */
    suspend fun verify(
        integrityToken: String,
        nonce: String,
        feature: String,
    ): IntegrityVerifyOutcome
}

@Singleton
class DefaultPlayIntegrityApi @Inject constructor(
    private val client: HttpClient,
    private val config: SupabaseConfig,
    private val session: SessionStore,
) : PlayIntegrityApi {

    private fun HttpRequestBuilder.auth() {
        val token = requireNotNull(session.accessToken()) { "Please sign in again" }
        header("apikey", config.anonKey)
        header("Authorization", "Bearer $token")
        contentType(ContentType.Application.Json)
    }

    override suspend fun challenge(): IntegrityChallenge =
        client.post("${config.functionsUrl}/play-integrity/challenge") { auth() }.body()

    override suspend fun verify(
        integrityToken: String,
        nonce: String,
        feature: String,
    ): IntegrityVerifyOutcome {
        // A DENY is a normal, expected answer (409/400), so do not let Ktor's
        // global `expectSuccess` turn it into an exception before we read it.
        val response: HttpResponse = client.post("${config.functionsUrl}/play-integrity/verify") {
            auth()
            expectSuccess = false
            setBody(
                IntegrityVerifyRequest(
                    integrityToken = integrityToken,
                    nonce = nonce,
                    feature = feature,
                ),
            )
        }
        val body = runCatching { response.body<IntegrityVerifyResponse>() }.getOrNull()
        return IntegrityVerifyOutcome(httpStatus = response.status.value, body = body)
    }
}
