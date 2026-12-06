package app.gagachat.feature.chat.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GagaTiledMapProjectionTest {
    @Test
    fun dhakaCoordinatesRoundTripAcrossSupportedZoomLevels() {
        val latitude = 23.8759
        val longitude = 90.3795

        listOf(3, 10, 16, 18).forEach { zoom ->
            val (x, y) = mapWorld(latitude, longitude, zoom)
            val (restoredLatitude, restoredLongitude) = worldCoordinate(x, y, zoom)

            assertEquals(latitude, restoredLatitude, 0.000001)
            assertEquals(longitude, restoredLongitude, 0.000001)
        }
    }

    @Test
    fun projectionClampsLatitudeToWebMercatorLimit() {
        val (x, y) = mapWorld(90.0, 90.0, 16)
        val (latitude, longitude) = worldCoordinate(x, y, 16)

        assertTrue(latitude <= 85.0511)
        assertEquals(90.0, longitude, 0.000001)
    }

    @Test
    fun worldCoordinateWrapsLongitudeAcrossDateLine() {
        val (latitude, longitude) = worldCoordinate(2.5, 1.0, 1)

        assertEquals(0.0, latitude, 0.000001)
        assertEquals(-90.0, longitude, 0.000001)
    }
}
