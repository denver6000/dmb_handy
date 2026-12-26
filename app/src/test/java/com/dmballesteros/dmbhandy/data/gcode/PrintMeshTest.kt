package com.dmballesteros.dmbhandy.data.gcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PrintMeshTest {
    private fun box(x: Float, y: Float, w: Float, d: Float) = floatArrayOf(x, y, x + w, y, x + w, y + d, x, y + d)
    private fun FloatArray.reversedLoop() = toList().chunked(2).reversed().flatten().toFloatArray()
    private fun shape(vararg outlines: FloatArray, layers: Int = 1) =
        PrintShape((1..layers).map { PrintLayer(it * 2f, 2f, outlines.toList(), it.toDouble()) })

    private class Triangle(val tone: Int, val area: Float, val middle: List<Float>)

    private fun PrintMesh.triangles() = indices.toList().chunked(3).map { corners ->
        val (a, b, c) = corners.map { i -> List(3) { positions[i * 3 + it] } }
        val u = List(3) { b[it] - a[it] }
        val v = List(3) { c[it] - a[it] }
        val cross = List(3) { u[(it + 1) % 3] * v[(it + 2) % 3] - u[(it + 2) % 3] * v[(it + 1) % 3] }
        Triangle(
            tone = tones[corners[0]].toInt(),
            area = sqrt(cross.map { it * it }.sum()) / 2,
            middle = List(3) { (a[it] + b[it] + c[it]) / 3 },
        )
    }

    private fun PrintMesh.topArea() = triangles().filter { it.tone == TOP_TONE }.map { it.area }.sum()
    private fun PrintMesh.wallArea() = triangles().filter { it.tone != TOP_TONE }.map { it.area }.sum()

    @Test
    fun `a box gets four walls and a top`() {
        val mesh = buildPrintMesh(shape(box(100f, 50f, 10f, 20f)))!!
        assertEquals(200f, mesh.topArea(), 0.01f)
        assertEquals(120f, mesh.wallArea(), 0.01f)
        assertEquals(10 * 3, mesh.indices.size)
        assertEquals(listOf(10f, 2f, 20f), listOf(mesh.width, mesh.height, mesh.depth))
        // The middle of the base is at 0,0,0
        for (axis in 0..2) {
            val values = mesh.positions.toList().chunked(3).map { it[axis] }
            assertEquals(listOf(-5f, 0f, -10f)[axis], values.min(), 1e-4f)
            assertEquals(listOf(5f, 2f, 10f)[axis], values.max(), 1e-4f)
        }
    }

    @Test
    fun `walls facing the front left are lightest, whichever way the outline goes round`() {
        val outside = box(0f, 0f, 20f, 20f)
        val hole = box(5f, 5f, 10f, 10f)
        for (outlines in listOf(arrayOf(outside, hole), arrayOf(outside.reversedLoop(), hole), arrayOf(outside, hole.reversedLoop()))) {
            val walls = buildPrintMesh(shape(*outlines))!!.triangles().filter { it.tone != TOP_TONE }
            fun light(x: Float, z: Float) = walls.filter { abs(it.middle[0] - x) < 0.1f && abs(it.middle[2] - z) < 4f || abs(it.middle[2] - z) < 0.1f && abs(it.middle[0] - x) < 4f }
                .map { it.tone % DARK_LAYER }.distinct().single()
            // In the scene, the front is towards positive z. The walls of the hole look the other way.
            assertEquals(listOf(10, 7, 0, 0), listOf(light(0f, 10f), light(-10f, 0f), light(10f, 0f), light(0f, -10f)))
            assertEquals(listOf(0, 0, 7, 10), listOf(light(0f, 5f), light(-5f, 0f), light(5f, 0f), light(0f, -5f)))
        }
    }

    @Test
    fun `the newest upper side and the outlines above it can be found`() {
        val mesh = buildPrintMesh(shape(box(0f, 0f, 5f, 5f), layers = 4))!!
        assertEquals(54..59, mesh.topRange(2))
        assertTrue(mesh.topRange(0).isEmpty())
        // Four lines, so eight ends, for each layer
        assertEquals(32, mesh.guides.size)
        assertEquals(listOf(0, 8, 24, 32), listOf(0, 1, 3, 4).map(mesh::firstGuide))
        assertEquals(setOf(4f), mesh.guides.slice(8 until 16).map { mesh.positions[it * 3 + 1] }.toSet())
    }

    @Test
    fun `holes stay open and islands inside them are filled`() {
        val mesh = buildPrintMesh(shape(box(0f, 0f, 30f, 30f), box(5f, 5f, 20f, 20f), box(12f, 12f, 4f, 4f), box(50f, 3f, 5f, 5f)))!!
        assertEquals(900f - 400f + 16f + 25f, mesh.topArea(), 0.05f)
    }

    @Test
    fun `slanted and inward corners are filled exactly`() {
        // An arrow pointing right, with a notch in its back
        val arrow = floatArrayOf(0f, 0f, 10f, 5f, 0f, 10f, 4f, 5f)
        assertEquals(30f, buildPrintMesh(shape(arrow))!!.topArea(), 0.01f)
        val circle = FloatArray(128) { i -> (i / 2 * Math.PI / 32).let { if (i % 2 == 0) 10 * cos(it) else 10 * sin(it) }.toFloat() }
        val mesh = buildPrintMesh(shape(circle))!!
        assertEquals(313.65f, mesh.topArea(), 0.2f)
        assertTrue("strips are joined", mesh.indices.size < 64 * 6 + 64 * 6)
    }

    @Test
    fun `the print isn't mirrored`() {
        // Seen from above with y going up, this corner piece is wide at the bottom and extends upwards on the left.
        val mesh = buildPrintMesh(shape(floatArrayOf(0f, 0f, 10f, 0f, 10f, 2f, 2f, 2f, 2f, 10f, 0f, 10f)))!!
        // Seen from above in the scene, up is towards negative z.
        val top = mesh.triangles().filter { it.tone == TOP_TONE }
        assertTrue(top.none { it.middle[0] > 0 && it.middle[2] < 0 })
        assertTrue(top.any { it.middle[0] < 0 && it.middle[2] < 0 })
    }

    @Test
    fun `a smaller count shows fewer layers`() {
        val mesh = buildPrintMesh(shape(box(0f, 0f, 5f, 5f), layers = 4))!!
        assertEquals(listOf(0, 30, 60, 120, 120), listOf(0, 1, 2, 4, 9).map(mesh::indexCount))
        val highest = mesh.indices.take(mesh.indexCount(2)).maxOf { mesh.positions[it * 3 + 1] }
        assertEquals(4f, highest, 0f)
    }

    @Test
    fun `the nozzle goes round the longest outline`() {
        val mesh = buildPrintMesh(shape(box(1f, 1f, 2f, 2f), box(0f, 0f, 10f, 10f)))!!
        assertEquals(-5f to 5f, mesh.nozzleAt(layer = 1, part = 0f))
        assertEquals(5f to 5f, mesh.nozzleAt(layer = 1, part = 0.25f))
        assertEquals(5f to 0f, mesh.nozzleAt(layer = 1, part = 0.375f))
        assertEquals(-5f to 5f, mesh.nozzleAt(layer = 7, part = 1f))
    }

    @Test
    fun `a big print gets fewer layers that follow the printer's count`() {
        val mesh = buildPrintMesh(shape(box(0f, 0f, 5f, 5f), layers = 10), maxPoints = 20)!!
        assertEquals(5 * 30, mesh.indices.size)
        assertEquals(listOf(0, 0, 30, 30, 60, 150), listOf(0, 1, 2, 3, 4, 10).map(mesh::indexCount))
        assertEquals(20f, mesh.positions.toList().chunked(3).maxOf { it[1] }, 0f)
        assertEquals(6f, mesh.printedHeight(3), 0f)
    }

    @Test
    fun `without outlines there is nothing to show`() {
        assertNull(buildPrintMesh(PrintShape(emptyList())))
        assertNull(buildPrintMesh(shape()))
    }
}
