package com.bravobytes.scanico.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomTest {
    @Test
    fun keepsThePointBetweenTheFingersStill() {
        val zoom = Zoom().transform(100f, -50f, 0f, 0f, 2f, 1000, 1000)
        // El punto p de la hoja se ve en p * scale + desplazamiento.
        assertEquals(100f, 100f * zoom.scale + zoom.x, 0.01f)
        assertEquals(-50f, -50f * zoom.scale + zoom.y, 0.01f)
    }

    @Test
    fun staysBetweenFullPageAndMaximum() {
        assertEquals(Zoom(), Zoom().transform(0f, 0f, 30f, 30f, 0.5f, 1000, 1000))
        assertEquals(Zoom.MAX, Zoom(scale = 4f).transform(0f, 0f, 0f, 0f, 10f, 1000, 1000).scale, 0f)
    }

    @Test
    fun panStopsAtTheEdge() {
        val zoom = Zoom(scale = 2f).transform(0f, 0f, 9000f, -9000f, 1f, 1000, 600)
        assertEquals(500f, zoom.x, 0f)
        assertEquals(-300f, zoom.y, 0f)
    }

    @Test
    fun doubleTapZoomsInAndBack() {
        val near = Zoom().toggle(10f, 10f, 1000, 1000)
        assertEquals(Zoom.DOUBLE_TAP, near.scale, 0f)
        assertEquals(Zoom(), near.toggle(10f, 10f, 1000, 1000))
    }
}
