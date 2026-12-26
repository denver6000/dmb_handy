package com.dmballesteros.dmbhandy.ui.workshop

import org.junit.Assert.assertEquals
import org.junit.Test

class RotationsTest {
    /** Turns the z axis with a rotation, which should give back the direction we started with. */
    private fun turnedZ(q: List<Float>): List<Float> {
        val (x, y, z, w) = q
        return listOf(2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y))
    }

    @Test
    fun `each rotation turns the z axis into the direction`() {
        val directions = listOf(
            listOf(0f, 0f, 1f), listOf(0f, 0f, -1f), listOf(0f, 1f, 0f), listOf(1f, 0f, 0f), listOf(-0.6f, 0f, -0.8f),
            listOf(0.48f, 0.6f, -0.64f),
        )
        val rotations = rotationsTo(directions.flatten().toFloatArray()).toList().chunked(4)
        for ((direction, rotation) in directions.zip(rotations)) {
            assertEquals(1f, rotation.map { it * it }.sum(), 1e-5f)
            for ((expected, actual) in direction.zip(turnedZ(rotation))) assertEquals("$direction", expected, actual, 1e-5f)
        }
    }
}
