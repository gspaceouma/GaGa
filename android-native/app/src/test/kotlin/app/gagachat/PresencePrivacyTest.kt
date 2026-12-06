package app.gagachat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresencePrivacyTest {
    @Test fun onlineRequiresPermissionToShowLastSeen() {
        assertTrue(presenceAllowed(requestedOnline = true, shareLastSeen = true))
        assertFalse(presenceAllowed(requestedOnline = true, shareLastSeen = false))
    }

    @Test fun appBackgroundNeverAdvertisesOnline() {
        assertFalse(presenceAllowed(requestedOnline = false, shareLastSeen = true))
        assertFalse(presenceAllowed(requestedOnline = false, shareLastSeen = false))
    }
}
