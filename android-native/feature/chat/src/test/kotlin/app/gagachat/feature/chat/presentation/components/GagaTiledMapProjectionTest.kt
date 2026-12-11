package app.gagachat.feature.chat.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GagaTiledMapProjectionTest {

    @Test
    fun dhakaCoordinatesRoundTripAtStreetZoom() {
        val latitude = 23.8103
        val longitude = 90.4125
        val (x, y) = mapWorld(latitude, longitude, zoom = 16)
        val (actualLatitude, actualLongitude) = worldCoordinate(x, y, zoom = 16)

        assertEquals(latitude, actualLatitude, 1e-6)
        assertEquals(longitude, actualLongitude, 1e-6)
    }

    @Test
    fun longitudeWrapsAcrossTheAntimeridian() {
        val (x, y) = mapWorld(0.0, 181.0, zoom = 5)
        val (latitude, longitude) = worldCoordinate(x, y, zoom = 5)

        assertEquals(0.0, latitude, 1e-6)
        assertEquals(-179.0, longitude, 1e-6)
    }

    @Test
    fun latitudeIsClampedToWebMercatorLimits() {
        val (_, northY) = mapWorld(90.0, 0.0, zoom = 8)
        val (_, southY) = mapWorld(-90.0, 0.0, zoom = 8)
        val (_, northLatitude) = worldCoordinate(128.0, northY, zoom = 8)
        val (_, southLatitude) = worldCoordinate(128.0, southY, zoom = 8)

        assertTrue(northLatitude <= 85.0512)
        assertTrue(southLatitude >= -85.0512)
    }
}
