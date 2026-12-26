package com.dmballesteros.dmbhandy.ui.workshop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WIDTH = 390f
private const val HEIGHT = 844f
private val DESIGN_BENCH = 106.89f to 612.20f
private val DESIGN_SHELF = 271.39f to 349.10f
private val DESIGN_PANEL = 181.40f to 319.60f
private val DESIGN_AMS = 181.18f to 161.70f

/** Expected places come from running the design's own code. */
class WorkshopLayoutTest {
    private val room = Look(turn = 0.12f, yaw = 0.16f, pitch = 0.07f, zoom = 0f, close = 0f)
    private fun camera(look: Look = room, focus: Focus? = null, panel: Aim? = null, scale: Float = 1f) =
        roomCamera(WIDTH * scale, HEIGHT * scale, 2, look, focus, panel)

    private fun assertAt(x: Float, y: Float, point: Pair<Float, Float>?) {
        assertEquals(x, point!!.first, 0.2f)
        assertEquals(y, point.second, 0.2f)
    }

    @Test
    fun `the room looks like the design`() {
        val view = camera()
        assertAt(DESIGN_BENCH.first, DESIGN_BENCH.second, view.project(Point3(-27f, 50f, 61f)))
        assertAt(DESIGN_SHELF.first, DESIGN_SHELF.second, view.project(Point3(27f, 46f, 150f)))
        // Twice the pixels gives the same picture
        val large = camera(scale = 2f).project(Point3(-27f, 50f, 61f))!!
        assertAt(DESIGN_BENCH.first, DESIGN_BENCH.second, large.first / 2 to large.second / 2)
    }

    @Test
    fun `close to a printer looks like the design`() {
        val focus = focusOn(Point3(-27f, 30f, 75f), hasAms = true, isLite = false)
        val view = camera(room.copy(zoom = 1f), focus)
        assertAt(DESIGN_PANEL.first, DESIGN_PANEL.second, view.project(focus.print.topLeft))
        assertAt(DESIGN_AMS.first, DESIGN_AMS.second, view.project(focus.ams!!.topLeft))
    }

    @Test
    fun `an open panel is straight ahead with the design's own pixels`() {
        val focus = focusOn(Point3(-27f, 30f, 75f), hasAms = true, isLite = false)
        val matrix = camera(room.copy(zoom = 1f, close = 1f), focus, focus.print.aim).matrixFor(focus.print)!!
        // 350 wide, in the middle of the 390 wide screen, not turned or stretched
        val expected = floatArrayOf(1f, 0f, 20f, 0f, 1f, 395f - 175f, 0f, 0f, 1f)
        for (i in expected.indices) assertEquals("number $i", expected[i], matrix[i], 0.02f)
    }

    @Test
    fun `the matrix of a panel agrees with where its corners are`() {
        val focus = focusOn(Point3(27f, 30f, 75f), hasAms = true, isLite = true)
        val view = camera(room.copy(zoom = 1f, yaw = -0.3f), focus, scale = 2.7f)
        val m = view.matrixFor(focus.print)!!
        val x = PANEL_WIDTH * 2.7f
        val y = focus.print.height * 2.7f
        val w = m[6] * x + m[7] * y + m[8]
        val corner = focus.print.topLeft + focus.print.across * 44f - Point3(0f, 0f, focus.print.height * PANEL_CM)
        assertAt((m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w, view.project(corner))
    }

    @Test
    fun `an AMS lite makes room beside its printer`() {
        assertEquals(listOf(-27.5f, 27.5f), spotsFor(2, emptySet()).take(2).map { it.at.x })
        val (left, right) = spotsFor(2, setOf(1))
        assertEquals(-63 + 7 + 19.5f, left.at.x, 0.01f)
        assertEquals(63 - 7 - 66 + 19.5f, right.at.x, 0.01f)
        assertTrue(right.middle > right.at.x)
    }

    @Test
    fun `printers keep their places and new ones take the first free one`() {
        assertEquals(mapOf(1L to 3, 2L to 0, 3L to 1), placesFor(listOf(1, 2, 3), mapOf(1L to 3)))
        assertEquals(mapOf(1L to 2, 2L to 0), placesFor(listOf(1, 2), mapOf(1L to 2, 2L to 2)))
        assertEquals(emptyMap<Long, Int>(), placesFor(emptyList(), mapOf(9L to 1)))
        assertEquals(2, levelsFor(listOf(0, 3)))
        assertEquals(3, levelsFor(listOf(4)))
    }

    @Test
    fun `a tap finds the printer under it`() {
        val spots = spotsFor(2, emptySet())
        for (turn in listOf(-0.4f, 0f, 0.4f)) spots.forEachIndexed { i, spot ->
            val view = camera(room.copy(turn = turn))
            val (x, y) = view.project(spot.at + Point3(0f, 0f, 23f))!!
            assertEquals(listOf(i), spots.indices.filter { view.isOn(x, y, spots[it].at, hasAms = false, isLite = false) })
        }
        assertFalse(camera().isOn(5f, 5f, spots[0].at, hasAms = true, isLite = false))
        assertNull(camera().project(Point3(0f, 900f, 100f)))
    }

    @Test
    fun `a dragged printer goes to the nearest spot`() {
        val spots = spotsFor(2, emptySet())
        val view = camera()
        for ((i, spot) in spots.withIndex()) {
            val (x, y) = view.project(Point3(spot.at.x, 30f, spot.at.z + 23))!!
            assertEquals(i, nearestSpot(spots, view.underFinger(x, y) - Point3(0f, 0f, 23f)))
        }
    }

    @Test
    fun `a new printer fits between the header and its panel, also above the keyboard`() {
        for (bottom in listOf(560f, 300f)) for (spot in spotsFor(2, emptySet())) {
            val view = camera(room.copy(zoom = 1f, yaw = 0.3f), focusOnNew(spot.at, 90f, bottom, WIDTH, HEIGHT))
            for (x in listOf(-19.5f, 19.5f)) for (y in listOf(-19.5f, 19.5f)) for (z in listOf(0f, 46f)) {
                val (across, down) = view.project(spot.at + Point3(x, y, z))!!
                assertTrue("$across, $down above $bottom", down in 90f..bottom && across in 0f..WIDTH)
            }
        }
    }
}
