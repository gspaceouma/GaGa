package app.gagachat.feature.chat.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaViewerGestureTest {
    @Test fun panIsClampedToVisibleZoomedViewport() {
        assertEquals(500f, clampMediaViewerOffset(900f, 500f, 3f), 0.01f)
        assertEquals(-500f, clampMediaViewerOffset(-900f, 500f, 3f), 0.01f)
    }

    @Test fun unzoomedPhotoCannotBePannedOffScreen() {
        assertEquals(0f, clampMediaViewerOffset(120f, 500f, 1f), 0.01f)
        assertEquals(0f, clampMediaViewerOffset(-120f, 500f, 1f), 0.01f)
    }

    @Test fun zoomAndViewportInputsAreSafelyBounded() {
        assertEquals(0f, clampMediaViewerOffset(120f, 500f, 0.2f), 0.01f)
        assertEquals(1000f, clampMediaViewerOffset(5000f, 500f, 5f), 0.01f)
        assertEquals(0f, clampMediaViewerOffset(120f, -1f, 3f), 0.01f)
    }
}
