package com.dmballesteros.dmbhandy.data.gcode

import java.io.BufferedReader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Smaller details than this can't be seen on a phone.
private const val DETAIL = 0.1f

// The nozzle stops just short of where a wall began, to hide the seam.
private const val LARGEST_SEAM = 1.5f

/**
 * Finds the form of a print in G-code from Bambu Studio or OrcaSlicer.
 *
 * Both write what they are printing as comments. We keep the outer walls and skip the rest, as infill
 * and inner walls can't be seen from outside:
 *
 *     ; CHANGE_LAYER
 *     ; Z_HEIGHT: 0.4
 *     ; LAYER_HEIGHT: 0.2
 *     ; FEATURE: Outer wall
 *     G1 X10 Y10 F30000      move without printing
 *     G1 X20 Y10 E.5         print a line
 *
 * Reads line by line, because a big print can be hundreds of MB.
 */
fun readPrintShape(gcode: BufferedReader): PrintShape = GcodeReader().apply { gcode.forEachLine(::read) }.finish()

private class GcodeReader {
    private val layers = mutableListOf<PrintLayer>()
    private val marks = mutableListOf<ProgressMark>()

    private var x = 0f
    private var y = 0f
    private var isMoveRelative = false
    private var isExtrusionRelative = false
    private var extruderPosition = 0.0
    private var filamentUsed = 0.0

    // Everything before the first layer is preparation, such as cleaning the nozzle.
    private var isInLayer = false
    private var top = 0f
    private var height = 0f
    private var outlines = mutableListOf<FloatArray>()

    private var isOuterWall = false
    private val path = PointList()
    private var pathHasOuterWall = false

    fun read(line: String) {
        when {
            line.startsWith(";") -> readComment(line)
            line.startsWith("G1 ") || line.startsWith("G0 ") -> move(line)
            line.startsWith("G2 ") -> arc(line, isClockwise = true)
            line.startsWith("G3 ") -> arc(line, isClockwise = false)
            line.startsWith("M73 ") -> number(line, 'P')?.let { marks += ProgressMark(it.toInt(), filamentUsed) }
            line.startsWith("G92") -> number(line, 'E')?.let { extruderPosition = it }
            line.startsWith("G90") -> isMoveRelative = false
            line.startsWith("G91") -> isMoveRelative = true
            line.startsWith("M82") -> isExtrusionRelative = false
            line.startsWith("M83") -> isExtrusionRelative = true
        }
    }

    fun finish(): PrintShape {
        endLayer()
        return PrintShape(layers, marks)
    }

    private fun readComment(line: String) {
        when {
            line.startsWith("; CHANGE_LAYER") -> {
                endLayer()
                if (!isInLayer) startOfPrint()
            }
            line.startsWith("; Z_HEIGHT:") -> top = valueOf(line) ?: top
            line.startsWith("; LAYER_HEIGHT:") -> height = valueOf(line) ?: height
            // A wall can change to "Overhang wall" and back halfway round, so this doesn't end the path.
            line.startsWith("; FEATURE:") -> isOuterWall = line.endsWith("Outer wall")
        }
    }

    private fun startOfPrint() {
        isInLayer = true
        filamentUsed = 0.0
        marks.replaceAll { ProgressMark(it.percent, 0.0) }
    }

    private fun endLayer() {
        endPath()
        if (isInLayer) layers += PrintLayer(top, height, outlines, filamentUsed)
        outlines = mutableListOf()
    }

    private fun move(line: String) {
        val toX = target(line, 'X', x)
        val toY = target(line, 'Y', y)
        val extruded = extrude(line)
        val isMoving = toX != x || toY != y
        // "G1 F9300" only sets the speed. Slicers do that in the middle of a wall.
        if (!isMoving && extruded == 0.0) return
        val isPrinting = isMoving && extruded > 0
        if (isPrinting) startPath() else endPath()
        x = toX
        y = toY
        if (isPrinting) path.add(x, y)
    }

    /** Turns part of a circle into short lines. I and J say where its centre is, seen from the start. */
    private fun arc(line: String, isClockwise: Boolean) {
        val centerX = x + (number(line, 'I') ?: 0.0).toFloat()
        val centerY = y + (number(line, 'J') ?: 0.0).toFloat()
        val toX = target(line, 'X', x)
        val toY = target(line, 'Y', y)
        val isPrinting = extrude(line) > 0
        if (isPrinting) {
            startPath()
            val radius = hypot(x - centerX, y - centerY)
            val from = atan2(y - centerY, x - centerX)
            var turn = atan2(toY - centerY, toX - centerX) - from
            val fullTurn = (2 * PI).toFloat()
            if (isClockwise && turn >= 0) turn -= fullTurn
            if (!isClockwise && turn <= 0) turn += fullTurn
            // The largest step that stays within DETAIL of the real circle
            val step = if (radius > DETAIL) 2 * acos(1 - DETAIL / radius) else fullTurn / 4
            val steps = ceil(abs(turn) / step).toInt().coerceAtLeast(1)
            for (i in 1 until steps) {
                val angle = from + turn * i / steps
                path.add(centerX + radius * cos(angle), centerY + radius * sin(angle))
            }
            path.add(toX, toY)
        } else {
            endPath()
        }
        x = toX
        y = toY
    }

    private fun startPath() {
        if (path.size == 0) path.add(x, y)
        if (isOuterWall) pathHasOuterWall = true
    }

    private fun endPath() {
        if (isInLayer && pathHasOuterWall) path.closedLoop()?.let { outlines += it }
        path.clear()
        pathHasOuterWall = false
    }

    /** How much filament this line pushes out. Pulling it back is negative. */
    private fun extrude(line: String): Double {
        val value = number(line, 'E') ?: return 0.0
        val amount = if (isExtrusionRelative) value else value - extruderPosition
        extruderPosition += amount
        filamentUsed += amount
        return amount
    }

    private fun target(line: String, axis: Char, now: Float): Float {
        val value = number(line, axis)?.toFloat() ?: return now
        return if (isMoveRelative) now + value else value
    }
}

private fun valueOf(comment: String) = comment.substringAfter(':').trim().toFloatOrNull()

/** The number after [letter], as in "X12.5". Null if the line doesn't have it. */
private fun number(line: String, letter: Char): Double? {
    val end = line.indexOf(';').let { if (it < 0) line.length else it }
    var at = line.indexOf(letter, startIndex = 2)
    while (at in 0 until end && line[at - 1] != ' ') at = line.indexOf(letter, at + 1)
    if (at !in 0 until end) return null
    var stop = at + 1
    while (stop < end && line[stop] != ' ') stop++
    return line.substring(at + 1, stop).toDoubleOrNull()
}

/** Points as x, y, x, y, without making an object for each of them. */
private class PointList {
    private var values = FloatArray(256)
    var size = 0
        private set

    fun add(x: Float, y: Float) {
        if (size * 2 == values.size) values = values.copyOf(values.size * 2)
        values[size * 2] = x
        values[size * 2 + 1] = y
        size++
    }

    fun clear() {
        size = 0
    }

    /** The path as a loop with only the points that matter, or null if it doesn't return to its start. */
    fun closedLoop(): FloatArray? {
        if (size < 3 || distance(0, size - 1) > LARGEST_SEAM) return null
        val keep = BooleanArray(size)
        // Cut the loop at the point farthest from its start, then thin out both halves.
        val far = (1 until size).maxBy { distance(0, it) }
        keep[0] = true
        keep[far] = true
        thin(0, far, keep)
        thin(far, size - 1, keep)
        keep[size - 1] = distance(0, size - 1) > DETAIL
        val kept = (0 until size).filter { keep[it] }
        if (kept.size < 3) return null
        return FloatArray(kept.size * 2) { values[kept[it / 2] * 2 + it % 2] }
    }

    /** Douglas-Peucker: keep the point farthest from a straight line, then repeat on both sides of it. */
    private fun thin(first: Int, last: Int, keep: BooleanArray) {
        val todo = ArrayDeque(listOf(first to last))
        while (todo.isNotEmpty()) {
            val (from, to) = todo.removeLast()
            var farthest = -1
            var most = DETAIL
            for (i in from + 1 until to) {
                val away = distanceToLine(i, from, to)
                if (away > most) {
                    most = away
                    farthest = i
                }
            }
            if (farthest < 0) continue
            keep[farthest] = true
            todo += from to farthest
            todo += farthest to to
        }
    }

    private fun distance(a: Int, b: Int) = hypot(values[a * 2] - values[b * 2], values[a * 2 + 1] - values[b * 2 + 1])

    private fun distanceToLine(point: Int, from: Int, to: Int): Float {
        val length = distance(from, to)
        if (length == 0f) return distance(point, from)
        val dx = values[to * 2] - values[from * 2]
        val dy = values[to * 2 + 1] - values[from * 2 + 1]
        return abs(dx * (values[point * 2 + 1] - values[from * 2 + 1]) - dy * (values[point * 2] - values[from * 2])) / length
    }
}
