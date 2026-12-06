package app.gagachat.feature.chat.presentation.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.gagachat.core.ui.theme.GagaTheme
import java.io.File
import org.junit.Rule
import org.junit.Test

class MediaReviewSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sendActionStaysVisibleWhileReviewDetailsScroll() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "media-review-footer-test").apply { mkdirs() }
        val uris = (0 until 10).map { index ->
            val file = File(directory, "photo-$index.png")
            val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(40 + index * 10, 120, 80))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            Uri.fromFile(file)
        }
        try {
            compose.setContent {
                GagaTheme {
                    Surface {
                        MediaReviewSheet(
                            uris = uris,
                            onDismiss = {},
                            onSend = { _, _, _ -> },
                            recipientName = "GaGa test contact",
                        )
                    }
                }
            }

            compose.onNodeWithText("10/10 selected · edit, reorder, restore originals or remove before sending")
                .assertIsDisplayed()
            val send = compose.onNodeWithTag("media-review-send")
            send.assertIsDisplayed()

            // Scroll the review content to its final controls. The send footer
            // is outside that scroll container and must remain on-screen.
            compose.onNodeWithText("Original photo quality").performScrollTo().assertIsDisplayed()
            send.assertIsDisplayed()
        } finally {
            directory.listFiles()?.forEach(File::delete)
            directory.delete()
        }
    }
}
