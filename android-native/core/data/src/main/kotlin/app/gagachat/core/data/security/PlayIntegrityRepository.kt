package app.gagachat.core.data.security

import app.gagachat.core.network.integrity.IntegrityTokenProvider
import app.gagachat.core.network.integrity.PlayIntegrityApi
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Features the `play-integrity` Edge Function has a policy for.
 *
 * The wire name is sent to the server, which rejects anything it does not know
 * instead of defaulting to the weakest tier.
 */
enum class IntegrityFeature(val wireName: String) {
    SIGN_IN("sign_in"),
    CHAT("chat"),
    WALLET_TRANSFER("wallet_transfer"),
    VIRTUAL_CARD("virtual_card"),
    ACCOUNT_RECOVERY("account_recovery"),
}

/**
 * Per-feature enforcement switches.
 *
 * These are deliberately **off**. The server-side verifier exists and is
 * tested, but the Play Integrity API is not enabled in the Cloud project and
 * the Cloud project is not linked to the Play listing. Turning a flag on before
 * that work lands would deny every genuine user, so the client is wired but
 * inert until the operator flips the matching flag after the external setup in
 * `docs/PLAY_INTEGRITY.md`.
 */
object PlayIntegrityPolicy {
    const val ENFORCE_SIGN_IN: Boolean = false
    const val ENFORCE_CHAT: Boolean = false
    const val ENFORCE_WALLET_TRANSFER: Boolean = false
    const val ENFORCE_VIRTUAL_CARD: Boolean = false
    const val ENFORCE_ACCOUNT_RECOVERY: Boolean = false

    fun isEnforced(feature: IntegrityFeature): Boolean = when (feature) {
        IntegrityFeature.SIGN_IN -> ENFORCE_SIGN_IN
        IntegrityFeature.CHAT -> ENFORCE_CHAT
        IntegrityFeature.WALLET_TRANSFER -> ENFORCE_WALLET_TRANSFER
        IntegrityFeature.VIRTUAL_CARD -> ENFORCE_VIRTUAL_CARD
        IntegrityFeature.ACCOUNT_RECOVERY -> ENFORCE_ACCOUNT_RECOVERY
    }
}

/**
 * The outcome of a server-evaluated integrity check.
 *
 * `Unavailable` is distinct from `Denied` on purpose: an outage must not be
 * reported to the user as "your device is untrusted". Callers that enforce a
 * feature treat both as a block (fail closed), but the copy differs.
 */
sealed interface IntegrityDecision {
    data class Allowed(val screenCaptureRisk: Boolean = false) : IntegrityDecision
    data class Denied(val reason: String) : IntegrityDecision
    data class Unavailable(val reason: String) : IntegrityDecision
}

interface PlayIntegrityRepository {
    /**
     * Runs challenge → token → verify. Never throws for an expected failure;
     * cancellation is rethrown so it is not misreported as a verdict.
     */
    suspend fun verify(feature: IntegrityFeature): IntegrityDecision
}

@Singleton
class DefaultPlayIntegrityRepository @Inject constructor(
    private val api: PlayIntegrityApi,
    private val tokenProvider: IntegrityTokenProvider,
) : PlayIntegrityRepository {

    override suspend fun verify(feature: IntegrityFeature): IntegrityDecision {
        val challenge = try {
            api.challenge()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            return IntegrityDecision.Unavailable("challenge_unavailable")
        }

        // The server requires at least 16 characters of nonce entropy. Reject a
        // malformed challenge here rather than sending a token that can never
        // match.
        if (challenge.nonce.length < MIN_NONCE_LENGTH) {
            return IntegrityDecision.Unavailable("challenge_invalid")
        }

        val token = tokenProvider.requestToken(challenge.nonce).getOrElse { error ->
            return IntegrityDecision.Unavailable(
                "token_unavailable:${error.javaClass.simpleName}",
            )
        }
        if (token.isBlank()) return IntegrityDecision.Unavailable("token_empty")

        val outcome = try {
            api.verify(
                integrityToken = token,
                nonce = challenge.nonce,
                feature = feature.wireName,
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            return IntegrityDecision.Unavailable("verify_unavailable")
        }

        val body = outcome.body ?: return IntegrityDecision.Unavailable("verify_unreadable")
        return when (body.verdict) {
            "ALLOW" -> IntegrityDecision.Allowed(screenCaptureRisk = body.screenCaptureRisk)
            "DENY" -> IntegrityDecision.Denied(body.reason ?: "denied")
            else -> IntegrityDecision.Unavailable(body.error ?: "verify_failed")
        }
    }

    private companion object {
        const val MIN_NONCE_LENGTH = 16
    }
}
