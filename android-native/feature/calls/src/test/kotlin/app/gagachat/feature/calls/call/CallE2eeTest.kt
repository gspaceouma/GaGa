package app.gagachat.feature.calls.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CallE2eeTest {

    @Test
    fun insecureDeterministicKeyExchangeRemainsDisabled() {
        assertFalse(CallE2ee.ENABLED)
        assertNull(CallE2ee.optionsFor("00000000-0000-0000-0000-000000000001"))
    }

    @Test
    fun blankCallIdDoesNotProduceEncryptionOptions() {
        assertNull(CallE2ee.optionsFor(""))
    }
}
