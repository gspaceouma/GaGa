package app.gagachat.feature.auth.presentation.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GoogleCredentialSignInTest {
    @Test fun nonceHashMatchesSha256Reference() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc"),
        )
        assertEquals(64, sha256Hex("nonce-example").length)
    }

    @Test fun providerGatedUntilGoogleConsoleAndSupabaseAuthAreVerified() {
        assertFalse(GoogleCredentialSignIn.enabled)
    }
}
