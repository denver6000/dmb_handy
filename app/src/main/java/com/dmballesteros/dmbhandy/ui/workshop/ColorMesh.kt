package com.dmballesteros.dmbhandy.ui.workshop

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** A colour as in the design, such as 0xC49A68. */
internal fun rgb(hex: Int, alpha: Float = 1f): Int = ((alpha * 255).roundToInt() shl 24) or (hex and 0xFFFFFF)

/** The design's light: [light] 1 is fully lit. */
internal fun shade(color: Int, light: Float): Int = color.mapChannels { ((it * 0.92f + 20) * light) }

/** Paints [over] on top, with [amount] from 0 to 1. */
internal fun Int.mixedWith(over: Int, amount: Float): Int {
    var shift = 24
    return mapChannels { shift -= 8; mix(it.toFloat(), (over shr shift and 0xFF).toFloat(), amount) }
}

private fun Int.mapChannels(change: (Int) -> Float): Int {
    fun Float.toChannel() = roundToInt().coerceIn(0, 255)
    val red = change(this shr 16 and 0xFF).toChannel()
    val green = change(this shr 8 and 0xFF).toChannel()
    val blue = change(this and 0xFF).toChannel()
    return (this and (0xFF shl 24)) or (red shl 16) or (green shl 8) or blue
}

/**
 * Collects flat, coloured shapes for the graphics chip. Each corner has the number of its colour in [colors].
 * Positions are in cm, as everywhere in the room.
 */
internal class ColorMesh {
    private val points = ArrayList<Point3>()
    private val pointColors = ArrayList<Int>()
    private val triangles = ArrayList<Int>()
    private val numbers = LinkedHashMap<Int, Int>()

    val positions: List<Point3> get() = points
    val colorNumbers: List<Int> get() = pointColors
    val indices: List<Int> get() = triangles
    val colors: List<Int> get() = numbers.keys.toList()
    val isEmpty get() = triangles.isEmpty()

    fun shape(color: Int, corners: List<Point3>) {
        val number = numbers.getOrPut(color) { numbers.size }
        val first = points.size
        for (corner in corners) {
            points += corner
            pointColors += number
        }
        for (i in 1 until corners.size - 1) triangles += listOf(first, first + i, first + i + 1)
    }

    fun shape(color: Int, vararg corners: Point3) = shape(color, corners.asList())

    /** Facing the viewer. */
    fun front(x0: Float, x1: Float, y: Float, z0: Float, z1: Float, color: Int) =
        shape(color, Point3(x0, y, z0), Point3(x1, y, z0), Point3(x1, y, z1), Point3(x0, y, z1))

    /** Lying down. */
    fun flat(x0: Float, x1: Float, y0: Float, y1: Float, z: Float, color: Int) =
        shape(color, Point3(x0, y0, z), Point3(x1, y0, z), Point3(x1, y1, z), Point3(x0, y1, z))

    /** Facing left or right. */
    fun wall(x: Float, y0: Float, y1: Float, z0: Float, z1: Float, color: Int) =
        shape(color, Point3(x, y0, z0), Point3(x, y1, z0), Point3(x, y1, z1), Point3(x, y0, z1))

    fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, top: Int, face: Int, side: Int) {
        flat(x0, x1, y0, y1, z1, top)
        flat(x0, x1, y0, y1, z0, side)
        wall(x0, y0, y1, z0, z1, side)
        wall(x1, y0, y1, z0, z1, side)
        front(x0, x1, y1, z0, z1, face)
        front(x0, x1, y0, z0, z1, side)
    }

    fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, color: Int) =
        box(x0, x1, y0, y1, z0, z1, color, color, color)

    /** The edges of a rectangle that faces the viewer. */
    fun frontEdges(x0: Float, x1: Float, y: Float, z0: Float, z1: Float, width: Float, color: Int) {
        front(x0, x1, y, z0, z0 + width, color)
        front(x0, x1, y, z1 - width, z1, color)
        front(x0, x0 + width, y, z0, z1, color)
        front(x1 - width, x1, y, z0, z1, color)
    }

    fun flatEdges(x0: Float, x1: Float, y0: Float, y1: Float, z: Float, width: Float, color: Int) {
        flat(x0, x1, y0, y0 + width, z, color)
        flat(x0, x1, y1 - width, y1, z, color)
        flat(x0, x0 + width, y0, y1, z, color)
        flat(x1 - width, x1, y0, y1, z, color)
    }

    /** A disc that faces left and right, like the side of a spool. */
    fun disc(x: Float, y: Float, z: Float, radius: Float, color: Int, sides: Int = 28) =
        shape(color, List(sides) { i -> onCircle(x, y, z, radius, i * 2 * PI.toFloat() / sides) })

    /** The round part of a roll whose axle runs from left to right. */
    fun roll(x0: Float, x1: Float, y: Float, z: Float, radius: Float, color: Int, sides: Int = 28, hasLines: Boolean = false) {
        for (i in 0 until sides) {
            val a = i * 2 * PI.toFloat() / sides
            val b = (i + 1) * 2 * PI.toFloat() / sides
            val light = 0.5f + 0.5f * max(0f, cos((a + b) / 2) * 0.6f + sin((a + b) / 2) * 0.8f)
            shape(
                shade(color, light * if (hasLines && i % 2 == 1) 0.93f else 1f),
                onCircle(x0, y, z, radius, a), onCircle(x1, y, z, radius, a), onCircle(x1, y, z, radius, b), onCircle(x0, y, z, radius, b),
            )
        }
    }

    /** A thin square tube along a line. */
    fun tube(line: List<Point3>, width: Float, color: Int) {
        val dark = color.mixedWith(rgb(0), 0.18f)
        val r = width / 2
        for ((a, b) in line.zipWithNext()) {
            val along = (b - a).toLength1()
            val out = (along cross Point3(0f, 1f, 0f)).let { if ((it dot it) < 1e-4f) Point3(1f, 0f, 0f) else it.toLength1() } * r
            val towards = (out cross along).toLength1() * r
            for ((s, t) in listOf(out to towards, out to towards * -1f, towards to out, towards to out * -1f)) {
                shape(if (s === out) color else dark, a - s + t, a + s + t, b + s + t, b - s + t)
            }
        }
    }
}

internal fun onCircle(x: Float, y: Float, z: Float, radius: Float, angle: Float) = Point3(x, y + radius * cos(angle), z + radius * sin(angle))
