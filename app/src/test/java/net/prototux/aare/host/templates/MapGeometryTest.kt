package net.prototux.aare.host.templates

import net.prototux.aare.host.templates.MapGeometry.Box
import net.prototux.aare.host.templates.MapGeometry.CutAxis
import net.prototux.aare.host.templates.MapGeometry.Obstacle
import org.junit.Assert.assertEquals
import org.junit.Test

class MapGeometryTest {
    private val map = Box(0f, 0f, 1000f, 500f)

    @Test
    fun noObstaclesIsTheWholeMap() {
        assertEquals(map, MapGeometry.unobstructed(map, emptyList()))
    }

    @Test
    fun startColumnAndEndStrips() {
        val card = Box(12f, 12f, 412f, 300f) // routing card, top start
        val eta = Box(12f, 380f, 412f, 488f) // travel estimate, bottom start
        val mapStrip = Box(920f, 250f, 988f, 488f) // map controls, bottom end
        val free = MapGeometry.unobstructed(map, listOf(card, eta, mapStrip))
        assertEquals(Box(412f, 0f, 920f, 500f), free)
    }

    @Test
    fun shortLandscapeRoutingCardStillTrimsStartColumn() {
        val wide = Box(0f, 0f, 1280f, 720f)
        val card = Obstacle(Box(16f, 16f, 460f, 190f), CutAxis.HORIZONTAL)
        val eta = Obstacle(Box(16f, 610f, 460f, 704f), CutAxis.HORIZONTAL)
        val actionStrip = Obstacle(Box(960f, 16f, 1264f, 88f), CutAxis.VERTICAL)
        val mapStrip = Obstacle(Box(1192f, 380f, 1264f, 704f), CutAxis.HORIZONTAL)
        val free = MapGeometry.unobstructedObstacles(wide, listOf(card, eta, actionStrip, mapStrip))
        assertEquals(Box(460f, 88f, 1192f, 720f), free)
    }

    @Test
    fun portraitTopAndBottomCards() {
        val tall = Box(0f, 0f, 600f, 1000f)
        val top = Box(12f, 12f, 588f, 300f)
        val bottom = Box(12f, 880f, 588f, 988f)
        assertEquals(Box(0f, 300f, 600f, 880f), MapGeometry.unobstructed(tall, listOf(top, bottom)))
    }

    @Test
    fun obstaclesOutsideTheMapAreIgnored() {
        assertEquals(map, MapGeometry.unobstructed(map, listOf(Box(-100f, -100f, -10f, -10f))))
    }
}
