package com.dmballesteros.dmbhandy.data.gcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.hypot

class GcodeReaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun read(gcode: String) = readPrintShape(gcode.trimIndent().reader().buffered())
    private fun layer(z: Double, body: String) = "; CHANGE_LAYER\n; Z_HEIGHT: $z\n; LAYER_HEIGHT: 0.2\n${body.trimIndent()}\n"
    private fun PrintShape.points(layer: Int = 0, loop: Int = 0) = layers[layer].outlines[loop].toList()

    private val square = """
        ; FEATURE: Outer wall
        G1 X10 Y10 F30000
        G1 X20 Y10 E1
        G1 X20 Y20 E1
        G1 X10 Y20 E1
        G1 X10 Y10.05 E1
    """
    private val corners = listOf(10f, 10f, 20f, 10f, 20f, 20f, 10f, 20f)

    @Test
    fun `an outer wall becomes a loop`() {
        val shape = read("M83\n" + layer(0.2, square) + layer(0.4, square))
        assertEquals(2, shape.layers.size)
        assertEquals(corners, shape.points(layer = 1))
        assertEquals(0.4f, shape.layers[1].top)
        assertEquals(0.2f, shape.layers[1].height)
        assertEquals(8.0, shape.filamentLength, 1e-9)
    }

    @Test
    fun `other features and the preparation before the first layer are skipped`() {
        val shape = read("M83\n" + square.trimIndent() + "\n" + layer(0.2, square.replace("Outer wall", "Inner wall")) + layer(0.4, square))
        assertEquals(listOf(0, 1), shape.layers.map { it.outlines.size })
        assertEquals(8.0, shape.filamentLength, 1e-9)
    }

    @Test
    fun `a wall that is partly overhang stays one loop`() {
        val mixed = square.trimIndent().replace("G1 X20 Y20 E1", "; FEATURE: Overhang wall\nG1 X20 Y20 E1\n; FEATURE: Outer wall")
        assertEquals(corners, read("M83\n" + layer(0.2, mixed)).points())
    }

    @Test
    fun `changing the speed halfway doesn't cut a wall`() {
        val slower = square.trimIndent().replace("G1 X20 Y20 E1", "G1 F9300\nM204 S5000\nG1 X20 Y20 E1\nG1 F3000")
        assertEquals(corners, read("M83\n" + layer(0.2, slower)).points())
    }

    @Test
    fun `points on a straight line are dropped`() {
        val extra = square.trimIndent().replace("G1 X20 Y10 E1", "G1 X13 Y10.02 E.3\nG1 X17 Y9.98 E.4\nG1 X20 Y10 E.3")
        assertEquals(corners, read("M83\n" + layer(0.2, extra)).points())
    }

    @Test
    fun `a wall that doesn't return to its start isn't a loop`() =
        assertEquals(0, read("M83\n" + layer(0.2, "; FEATURE: Outer wall\nG1 X0 Y0\nG1 X9 Y0 E1\nG1 X9 Y9 E1")).layers[0].outlines.size)

    @Test
    fun `arcs in both directions become round`() {
        for ((command, up) in listOf("G3" to 1, "G2" to -1)) {
            // Half a circle of 10 mm around 0,0, and then the other half
            val shape = read("M83\n" + layer(0.2, "; FEATURE: Outer wall\nG1 X10 Y0\n$command X-10 Y0 I-10 J0 E5\n$command X10 Y0 I10 J0 E5"))
            val points = shape.points().chunked(2)
            assertTrue("${points.size} points", points.size in 12..60)
            for ((x, y) in points) assertEquals(10f, hypot(x, y), 0.01f)
            assertTrue(command, points[1][1] * up > 0)
        }
    }

    @Test
    fun `relative moves and absolute extrusion are understood`() {
        val gcode = "M82\nG92 E0\n" + layer(
            0.2,
            "; FEATURE: Outer wall\nG90\nG1 X10 Y10\nG91\nG1 X10 E1\nG1 Y10 E2\nG1 E1\nG1 E2\nG1 X-10 E3",
        )
        assertEquals(3.0, read(gcode).filamentLength, 1e-9)
        val closed = "M83\n" + layer(0.2, "; FEATURE: Outer wall\nG90\nG1 X10 Y10\nG91\nG1 X10 E1\nG1 Y10 E1\nG1 X-10 E1\nG1 Y-10 E1")
        assertEquals(corners, read(closed).points())
    }

    @Test
    fun `progress follows the layer and the printer's marks inside it`() {
        // 16% passes before anything is printed. The second layer is reached at 50%.
        val shape = read(
            "M83\nM73 P0 R60\nM73 P16 R50\n" + layer(0.2, square) + "M73 P50 R30\n" +
                layer(0.4, square.trimIndent().replace("G1 X20 Y20 E1", "G1 X20 Y20 E1\nM73 P75 R15")),
        )
        assertEquals(0f, shape.progressAt(layer = 0, percent = 10))
        assertEquals(0f, shape.progressAt(layer = 1, percent = 16))
        assertEquals(0.5f, shape.progressAt(layer = 2, percent = 50))
        assertEquals(0.75f, shape.progressAt(layer = 2, percent = 80))
        // Without a percentage, or one that doesn't fit the layer, the layer decides.
        assertEquals(0.5f, shape.progressAt(layer = 2, percent = null))
        assertEquals(0.5f, shape.progressAt(layer = 2, percent = 3))
        assertEquals(0.5f, shape.progressAt(layer = 1, percent = 90))
        assertEquals(0.75f, shape.progressAt(layer = 99, percent = 100))
        assertEquals(0f, PrintShape(emptyList()).progressAt(5, 50))
    }

    @Test
    fun `fewer layers still fill the whole height`() {
        val shape = read("M83\n" + (1..10).joinToString("") { layer(it / 5.0, square) }).thinnedTo(4)
        assertEquals(4, shape.layers.size)
        assertEquals(2.0f, shape.layers.last().top)
        assertEquals(2.0f, shape.layers.map { it.height }.sum(), 1e-5f)
        assertEquals(40.0, shape.filamentLength, 1e-9)
    }

    @Test
    fun `a print file is read from its zip`() {
        fun zip(vararg names: String): File = folder.newFile().also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                for ((i, name) in names.withIndex()) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(("M83\n" + (0..i).joinToString("") { layer(0.2, square) }).toByteArray())
                }
            }
        }
        val file = zip("Metadata/plate_3.png", "Metadata/plate_10.gcode", "Metadata/plate_2.gcode")
        assertEquals(3, readPrintFile(file)!!.layers.size)
        assertEquals(2, readPrintFile(file, plate = 10)!!.layers.size)
        assertNull(readPrintFile(zip("3D/3dmodel.model")))
    }
}
