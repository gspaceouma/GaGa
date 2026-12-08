package app.gagachat.feature.qr

import org.junit.Assert.assertEquals
import org.junit.Test

class QrShareTest {

    @Test fun profileMessageUsesNameAndLink() {
        assertEquals(
            "Connect with Omar on GaGa Chat: https://oumaga-chat-app.web.app/profile/x",
            QrShare.profileMessage("Omar", "https://oumaga-chat-app.web.app/profile/x"),
        )
    }

    @Test fun profileMessageFallsBackWhenNameBlank() {
        assertEquals(
            "Connect with me on GaGa Chat: link",
            QrShare.profileMessage("   ", "link"),
        )
    }

    @Test fun fileNameSanitisesHandles() {
        assertEquals("GaGa-QR-omar.png", QrShare.fileName("omar"))
        assertEquals("GaGa-QR-omar.png", QrShare.fileName("@omar"))
        assertEquals("GaGa-QR-abc.png", QrShare.fileName("@a b/c"))
        assertEquals("GaGa-profile-QR.png", QrShare.fileName(null))
        assertEquals("GaGa-profile-QR.png", QrShare.fileName("///"))
    }

    @Test fun fileNameIsBounded() {
        val long = "a".repeat(80)
        assertEquals("GaGa-QR-${"a".repeat(32)}.png", QrShare.fileName(long))
    }

    @Test fun shareTitleIsPersonalised() {
        assertEquals("Share Omar's GaGa QR", QrShare.shareTitle("Omar"))
        assertEquals("Share GaGa QR code", QrShare.shareTitle(null))
        assertEquals("Share GaGa QR code", QrShare.shareTitle(" "))
    }
}
