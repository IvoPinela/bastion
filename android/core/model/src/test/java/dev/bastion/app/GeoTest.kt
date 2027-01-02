package dev.bastion.app

import dev.bastion.app.domain.ONE_PLACE_ZOOM
import dev.bastion.app.domain.fittingZoom
import dev.bastion.app.domain.project
import dev.bastion.app.domain.tiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    @Test
    fun theMiddleOfTheWorldIsTheMiddleOfTheMap() {
        val spot = project(0.0, 0.0, 0)
        assertEquals(128.0, spot.x, 0.001)
        assertEquals(128.0, spot.y, 0.001)
    }

    @Test
    fun farPlacesNeedToZoomOut() {
        val lisbon = 38.72 to -9.14
        assertEquals(ONE_PLACE_ZOOM, fittingZoom(listOf(lisbon), 300.0, 300.0))
        assertTrue(fittingZoom(listOf(lisbon, 41.15 to -8.61), 300.0, 300.0) < 9)
    }

    @Test
    fun tilesStayInsideTheWorld() {
        assertEquals(1, tiles(0, -100.0, -100.0, 400.0, 400.0).size)
    }
}
