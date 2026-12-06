package app.gagachat.feature.calls.call

import io.livekit.android.e2ee.E2EEOptions

/**
 * Gate for LiveKit frame-level end-to-end encryption.
 *
 * The previous implementation derived a shared key from the call id and a
 * constant embedded in the APK. That constant is recoverable by every app
 * installer, so the resulting key was not secret and must not be described as
 * end-to-end encryption.
 *
 * Until authenticated per-call key establishment is implemented (including
 * secure delivery to every admitted participant and key rotation), frame-level
 * E2EE stays disabled. LiveKit/WebRTC still provides transport encryption
 * (DTLS-SRTP); that is not the same as E2EE because the media server terminates
 * the transport.
 *
 * Do not replace this gate with a call-id hash, an APK constant, or a key
 * returned in a room token. A production design must bind key establishment to
 * authenticated participant device identities and protect it from the SFU.
 */
object CallE2ee {

    /** True only after a reviewed, authenticated per-call key exchange ships. */
    const val ENABLED = false

    /**
     * No frame-encryption options are issued until secure key establishment is
     * available. Keeping this nullable API preserves the existing LiveKit
     * connection path without falsely reporting E2EE.
     */
    @Suppress("UNUSED_PARAMETER")
    fun optionsFor(callId: String): E2EEOptions? = null
}
