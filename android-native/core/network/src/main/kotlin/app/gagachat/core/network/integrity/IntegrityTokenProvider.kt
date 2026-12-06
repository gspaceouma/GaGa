package app.gagachat.core.network.integrity

import android.content.Context
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityTokenRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Mints a Play Integrity token for a server-issued nonce.
 *
 * Kept behind an interface so the repository can be unit-tested on the JVM
 * without Play Services, and so a future standard-API migration is a single
 * implementation swap.
 */
interface IntegrityTokenProvider {
    suspend fun requestToken(nonce: String): Result<String>
}

/**
 * Classic Play Integrity request path.
 *
 * This intentionally uses `IntegrityTokenRequest.setNonce(...)` rather than the
 * standard `requestHash` API: the server verifier binds the token by comparing
 * `requestDetails.nonce` with the nonce it issued. A standard-API token has no
 * `nonce` field, so every request would fail `NONCE_MISMATCH`.
 */
@Singleton
class GooglePlayIntegrityTokenProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : IntegrityTokenProvider {

    override suspend fun requestToken(nonce: String): Result<String> =
        suspendCancellableCoroutine { continuation ->
            try {
                val manager = IntegrityManagerFactory.create(context)
                val request = IntegrityTokenRequest.builder()
                    .setNonce(nonce)
                    .build()
                manager.requestIntegrityToken(request)
                    .addOnSuccessListener { response ->
                        if (continuation.isActive) {
                            continuation.resume(Result.success(response.token()))
                        }
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(error))
                        }
                    }
            } catch (error: Throwable) {
                if (continuation.isActive) {
                    continuation.resume(Result.failure(error))
                }
            }
        }
}
