package com.dmballesteros.dmbhandy.ui.workshop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WIDTH = 1080f
private const val HEIGHT = 2408f
private const val DENSITY = 2.8125f

class ControlsTest {
    /** Every kind of printer, on the bench and on a shelf, on both sides, seen as when you arrive there. */
    private val views = listOf(-36.5f, 9.5f, 36.5f).flatMap { x ->
        listOf(Point3(x, 30f, 75f), Point3(x, 26f, 150f)).flatMap { spot ->
            listOf(focusOn(spot, hasAms = false, isLite = false), focusOn(spot, hasAms = true, isLite = false), focusOn(spot, hasAms = true, isLite = true))
        }
    }.map { it to roomCamera(WIDTH, HEIGHT, 2, Look(0.12f, if (it.side > 0) 0.16f else -0.16f, 0.07f, 1f, 0f), it, null) }

    private fun RoomCamera.box(card: Panel, area: Area): List<Pair<Float, Float>> =
        listOf(area.left to area.top, area.right to area.top, area.left to area.bottom, area.right to area.bottom).map { (u, v) -> project(card.face.at(u, v))!! }

    private val whole = Area(0f, 44f, 0f, PRINT_PANEL_HEIGHT * PANEL_CM)

    @Test
    fun `the whole card is on the screen, below the header`() {
        for ((focus, view) in views) for ((x, y) in view.box(focus.print, whole)) {
            assertTrue("$x, $y for ${focus.spot}, ${focus.isLite}", x in 0f..WIDTH && y in 88 * DENSITY..HEIGHT - (48 + 16 + 72) * DENSITY)
        }
    }

    @Test
    fun `the keys are large enough for a finger, also next to a large video`() {
        val flat = besideVideo(WIDTH, HEIGHT, WIDTH / 390, 900f, AMS_PANEL_HEIGHT)
        for ((card, view) in views.map { (focus, view) -> focus.print to view } + (flat.print to flat.camera)) for (key in KEYS) {
            val points = view.box(card, key)
            val wide = points[1].first - points[0].first
            val high = points[2].second - points[0].second
            // You can touch at least 48 dp around the middle, so this is only what you see.
            assertTrue("$wide by $high", wide >= 42 * DENSITY && high >= 42 * DENSITY)
        }
    }

    @Test
    fun `the cards next to a large video lie flat, as wide as the screen`() {
        val scale = WIDTH / 390
        val flat = besideVideo(WIDTH, HEIGHT, scale, 900f, AMS_PANEL_HEIGHT)
        val print = flat.camera.box(flat.print, whole)
        val ams = flat.camera.box(flat.ams!!, whole)
        assertEquals(12 * scale, print[0].first, 1f)
        assertEquals(378 * scale, ams[1].first, 1f)
        assertEquals(900f, print[0].second, 1f)
        assertEquals(print[0].second, print[1].second, 0.1f)
        assertTrue(print[1].first < ams[0].first)
    }

    @Test
    fun `tapping Stop twice does not stop the print`() {
        val stop = KEYS[1]
        assertTrue(KEEP_KEY.left <= stop.left && KEEP_KEY.right >= stop.right && KEEP_KEY.top <= stop.top && KEEP_KEY.bottom >= stop.bottom)
        assertTrue(KEYS[2].left > KEEP_KEY.right)
    }

    @Test
    fun `keys stick out towards you`() {
        for ((focus, _) in views) focus.print.face.out.let {
            assertEquals(1f, it dot it, 0.001f)
            assertTrue(it.y > 0.9f)
        }
    }

    @Test
    fun `a finger on the bar finds the layer it is on`() {
        for ((focus, view) in views) {
            val matrix = view.matrixFor(focus.print)!!
            for (layer in listOf(1, 60, 120, 239, 240)) {
                val onCard = BAR_LEFT + (layer - 1) / 239f * (BAR_RIGHT - BAR_LEFT)
                val (x, _) = view.project(focus.print.face.at(onCard * PANEL_CM, BAR_MIDDLE * PANEL_CM))!!
                assertEquals(layer, layerAt(matrix, view.scale, x, 240))
            }
            assertEquals(1, layerAt(matrix, view.scale, -200f, 240))
            assertEquals(240, layerAt(matrix, view.scale, 1300f, 240))
            assertEquals(1, layerAt(matrix, view.scale, 500f, 1))
        }
    }
}
