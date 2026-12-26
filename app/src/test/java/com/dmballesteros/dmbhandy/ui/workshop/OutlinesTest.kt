package com.dmballesteros.dmbhandy.ui.workshop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class OutlinesTest {
    private fun distance(p: Point3, a: Point3, b: Point3): Float {
        val along = b - a
        val t = (((p - a) dot along) / (along dot along)).coerceIn(0f, 1f)
        return (p - (a + along * t)).let { sqrt(it dot it) }
    }

    private fun distance(p: Point3, edges: List<List<Point3>>) = edges.minOf { line -> line.zipWithNext().minOf { (a, b) -> distance(p, a, b) } }

    @Test
    fun `each line starts on the outline with its own colour`() {
        for (isLite in listOf(false, true)) for (x in listOf(-30f, 30f)) {
            val spot = Point3(x, 27f, 75f)
            val links = focusOn(spot, hasAms = true, isLite = isLite).links
            assertEquals(listOf(PRINTER_OUTLINE, AMS_OUTLINE), links.map { it.color })
            val outlines = listOf(printerEdges(isOpen = isLite), amsEdges(isLite))
            for ((link, edges) in links zip outlines) assertTrue("$link", distance(link.from - spot, edges) < 0.05f)
        }
    }

    @Test
    fun `without an AMS only the printer has a line`() {
        assertEquals(listOf(PRINTER_OUTLINE), focusOn(Point3(-30f, 27f, 75f), hasAms = false, isLite = false).links.map { it.color })
    }

    @Test
    fun `an outline has one colour and no broken corners`() {
        for (edges in listOf(printerEdges(true), printerEdges(false), openBedEdges(), amsEdges(true), amsEdges(false))) {
            val mesh = outline(edges, AMS_OUTLINE)
            assertEquals(listOf(AMS_OUTLINE), mesh.colors)
            assertTrue(mesh.positions.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
        }
    }
}
