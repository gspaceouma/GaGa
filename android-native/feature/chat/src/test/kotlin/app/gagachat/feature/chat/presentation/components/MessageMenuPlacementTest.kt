package app.gagachat.feature.chat.presentation.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class MessageMenuPlacementTest {
    @Test fun bottomMessagePlacesMenuAboveWithoutClipping() {
        val placement = messageMenuPlacement(IntRect(200, 600, 350, 700), IntSize(360, 800), IntSize(336, 240), 12)
        assertTrue(placement.above)
        assertEquals(IntOffset(12, 348), placement.offset)
    }
    @Test fun topMessagePlacesMenuBelow() {
        val placement = messageMenuPlacement(IntRect(20, 40, 200, 100), IntSize(360, 800), IntSize(336, 240), 12)
        assertFalse(placement.above)
        assertEquals(IntOffset(12, 112), placement.offset)
    }
    @Test fun missingAnchorFallsBackToWindowCenter() {
        assertEquals(IntOffset(12, 280), messageMenuPlacement(null, IntSize(360, 800), IntSize(336, 240), 12).offset)
    }
    @Test fun smallWindowAndLargeTextNeverCreateNegativeOffsets() {
        val position = messageMenuPlacement(IntRect(5, 5, 30, 30), IntSize(100, 100), IntSize(120, 180), 12).offset
        assertEquals(IntOffset.Zero, position)
    }
}
