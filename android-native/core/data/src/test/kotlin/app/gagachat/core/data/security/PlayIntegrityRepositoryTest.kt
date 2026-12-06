package app.gagachat.core.data.security

import app.gagachat.core.network.integrity.IntegrityChallenge
import app.gagachat.core.network.integrity.IntegrityTokenProvider
import app.gagachat.core.network.integrity.IntegrityVerifyOutcome
import app.gagachat.core.network.integrity.IntegrityVerifyResponse
import app.gagachat.core.network.integrity.PlayIntegrityApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayIntegrityRepositoryTest {

    private val nonce = "0123456789abcdef0123456789abcdef"

    private class FakeApi(
        private val challengeFn: suspend () -> IntegrityChallenge = {
            IntegrityChallenge("0123456789abcdef0123456789abcdef")
        },
        private val verifyFn: suspend (String, String, String) -> IntegrityVerifyOutcome =
            { _, _, _ -> IntegrityVerifyOutcome(200, IntegrityVerifyResponse(verdict = "ALLOW")) },
    ) : PlayIntegrityApi {
        var lastFeature: String? = null
        var lastNonce: String? = null
        var lastToken: String? = null

        override suspend fun challenge(): IntegrityChallenge = challengeFn()

        override suspend fun verify(
            integrityToken: String,
            nonce: String,
            feature: String,
        ): IntegrityVerifyOutcome {
            lastToken = integrityToken
            lastNonce = nonce
            lastFeature = feature
            return verifyFn(integrityToken, nonce, feature)
        }
    }

    private class FakeTokens(
        private val result: Result<String> = Result.success("opaque-play-token"),
    ) : IntegrityTokenProvider {
        var requestedNonce: String? = null
        override suspend fun requestToken(nonce: String): Result<String> {
            requestedNonce = nonce
            return result
        }
    }

    @Test
    fun allowIsMappedAndForwardsTheServerNonceAndFeature() = runTest {
        val api = FakeApi()
        val tokens = FakeTokens()
        val repo = DefaultPlayIntegrityRepository(api, tokens)

        val decision = repo.verify(IntegrityFeature.WALLET_TRANSFER)

        assertTrue(decision is IntegrityDecision.Allowed)
        assertEquals(nonce, tokens.requestedNonce)
        assertEquals(nonce, api.lastNonce)
        assertEquals("wallet_transfer", api.lastFeature)
        assertEquals("opaque-play-token", api.lastToken)
    }

    @Test
    fun allowCarriesScreenCaptureRisk() = runTest {
        val api = FakeApi(
            verifyFn = { _, _, _ ->
                IntegrityVerifyOutcome(
                    200,
                    IntegrityVerifyResponse(verdict = "ALLOW", screenCaptureRisk = true),
                )
            },
        )
        val repo = DefaultPlayIntegrityRepository(api, FakeTokens())

        val decision = repo.verify(IntegrityFeature.CHAT)

        assertEquals(IntegrityDecision.Allowed(screenCaptureRisk = true), decision)
    }

    @Test
    fun denyKeepsTheStableServerReason() = runTest {
        val api = FakeApi(
            verifyFn = { _, _, _ ->
                IntegrityVerifyOutcome(
                    200,
                    IntegrityVerifyResponse(verdict = "DENY", reason = "NONCE_MISMATCH"),
                )
            },
        )
        val repo = DefaultPlayIntegrityRepository(api, FakeTokens())

        val decision = repo.verify(IntegrityFeature.WALLET_TRANSFER)

        assertEquals(IntegrityDecision.Denied("NONCE_MISMATCH"), decision)
    }

    @Test
    fun challengeOutageIsUnavailableNotDenied() = runTest {
        val api = FakeApi(challengeFn = { throw IllegalStateException("offline") })
        val repo = DefaultPlayIntegrityRepository(api, FakeTokens())

        val decision = repo.verify(IntegrityFeature.WALLET_TRANSFER)

        assertEquals(IntegrityDecision.Unavailable("challenge_unavailable"), decision)
    }

    @Test
    fun shortNonceIsRejectedBeforeMintingAToken() = runTest {
        val api = FakeApi(challengeFn = { IntegrityChallenge("short") })
        val tokens = FakeTokens()
        val repo = DefaultPlayIntegrityRepository(api, tokens)

        val decision = repo.verify(IntegrityFeature.WALLET_TRANSFER)

        assertEquals(IntegrityDecision.Unavailable("challenge_invalid"), decision)
        assertEquals(null, tokens.requestedNonce)
    }

    @Test
    fun tokenFailureIsUnavailable() = runTest {
        val repo = DefaultPlayIntegrityRepository(
            FakeApi(),
            FakeTokens(Result.failure(IllegalStateException("no play services"))),
        )

        val decision = repo.verify(IntegrityFeature.WALLET_TRANSFER)

        assertTrue(decision is IntegrityDecision.Unavailable)
        assertTrue((decision as IntegrityDecision.Unavailable).reason.startsWith("token_unavailable:"))
    }

    @Test
    fun unreadableVerifyBodyIsUnavailable() = runTest {
        val api = FakeApi(verifyFn = { _, _, _ -> IntegrityVerifyOutcome(503, null) })
        val repo = DefaultPlayIntegrityRepository(api, FakeTokens())

        val decision = repo.verify(IntegrityFeature.WALLET_TRANSFER)

        assertEquals(IntegrityDecision.Unavailable("verify_unreadable"), decision)
    }

    @Test
    fun errorEnvelopeIsUnavailableNotAllow() = runTest {
        val api = FakeApi(
            verifyFn = { _, _, _ ->
                IntegrityVerifyOutcome(
                    503,
                    IntegrityVerifyResponse(error = "PLAY_INTEGRITY_NOT_CONFIGURED"),
                )
            },
        )
        val repo = DefaultPlayIntegrityRepository(api, FakeTokens())

        val decision = repo.verify(IntegrityFeature.WALLET_TRANSFER)

        assertEquals(
            IntegrityDecision.Unavailable("PLAY_INTEGRITY_NOT_CONFIGURED"),
            decision,
        )
    }

    @Test
    fun cancellationPropagates() {
        // Deliberately not `runTest`: a CancellationException escaping a
        // runTest body is reported as a cancelled test rather than a verdict,
        // which is exactly the confusion this test is guarding against.
        val api = FakeApi(challengeFn = { throw CancellationException("cancelled") })
        val repo = DefaultPlayIntegrityRepository(api, FakeTokens())

        var caught: Throwable? = null
        runBlocking {
            try {
                repo.verify(IntegrityFeature.WALLET_TRANSFER)
            } catch (error: Throwable) {
                caught = error
            }
        }

        assertTrue("expected a CancellationException, got $caught", caught is CancellationException)
    }
}
