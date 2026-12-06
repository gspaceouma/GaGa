package app.gagachat.feature.chat.presentation.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.gagachat.core.ui.theme.GagaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Device checks for popup visibility and large-text interaction, without backend data. */
class MessageActionsVisualTest {
    @get:Rule val compose = createComposeRule()

    private fun render(dark: Boolean, scale: Float) {
        var clicked = false
        compose.setContent {
            GagaTheme(darkTheme = dark, textScale = scale) {
                MessageActionsPopup(Rect(20f, 100f, 200f, 180f), {}) {
                    MessageActionGrid(listOf(
                        MessageMenuAction("Favourite", Icons.Filled.Bookmark) { clicked = true },
                        MessageMenuAction("Delete", Icons.Filled.Delete) {},
                        MessageMenuAction("More", Icons.Filled.MoreHoriz) {},
                    ))
                }
            }
        }
        compose.onNodeWithTag("message-action-popup").assertIsDisplayed()
        compose.onNodeWithText("Favourite").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(clicked) }
    }

    @Test fun floatingMenuWorksInLightTheme() = render(false, 1f)
    @Test fun floatingMenuWorksInDarkThemeWithLargeText() = render(true, 2f)
}
