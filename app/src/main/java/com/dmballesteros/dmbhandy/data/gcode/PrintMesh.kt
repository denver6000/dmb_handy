package com.dmballesteros.dmbhandy.data.gcode

import kotlin.math.hypot
import kotlin.math.sqrt

// Walls that turn less than about 40 degrees look like one curved surface.
private const val SMOOTH_TURN = 0.77f

// Printed plastic is rounded at the edge of each layer. Leaning the light a little shows that.
// Any more gives ring patterns on a small screen, where layers are thinner than a pixel.
private const val LAYER_ROUNDING = 0.1f

/**
 * A print as triangles, which is all a graphics chip can draw.
 *
 * Every three [indices] make one triangle, and each index points to a corner in [positions] and [normals].
 * A normal is the direction a surface faces, which decides how much light it gets. Both hold x, y and z for
 * each corner, in mm, with the middle of the print's base at 0,0,0. Following SceneView, y points up here,
 * while z points up in G-code.
 */
class PrintMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val indices: IntArray,
    /**
     * How many of the [indices] are used up to and including each layer. The layers are stored from the bottom
     * up, so drawing only the first part of the mesh shows a half finished print, without building a new one.
     */
    private val layerEnds: IntArray,
    /** Height of the upper side of each layer. */
    private val layerTops: FloatArray,
    val width: Float,
    val height: Float,
    val depth: Float,
    /** The longest outline of each layer, which the nozzle follows. Each is x, z, x, z and so on. */
    private val nozzlePaths: List<FloatArray>,
) {
    /** How many indices to draw to show the first [layers] layers. */
    fun indexCount(layers: Int): Int = if (layers <= 0) 0 else layerEnds.getOrElse(layers - 1) { indices.size }

    /** How high the print is after the first [layers] layers. */
    fun printedHeight(layers: Int): Float = if (layers <= 0) 0f else layerTops.getOrElse(layers - 1) { height }

    /** Where the nozzle is, as x and z, after going the [part] (0 to 1) round the outline of a layer. */
    fun nozzleAt(layer: Int, part: Float): Pair<Float, Float> {
        val path = nozzlePaths.getOrNull((layer - 1).coerceIn(nozzlePaths.indices)) ?: return 0f to 0f
        if (path.isEmpty()) return 0f to 0f
        var left = path.loopLength() * part.coerceIn(0f, 1f)
        for (i in path.indices step 2) {
            val length = path.lineLength(i)
            if (left <= length && length > 0f) {
                val next = (i + 2) % path.size
                val along = left / length
                return path[i] + (path[next] - path[i]) * along to path[i + 1] + (path[next + 1] - path[i + 1]) * along
            }
            left -= length
        }
        return path[0] to path[1]
    }
}

/**
 * Null when the print has no outlines to show. A print with more than about [maxPoints] corners is drawn with
 * fewer, thicker layers, so it fits in the phone's memory.
 */
fun buildPrintMesh(shape: PrintShape, maxPoints: Int = 60_000): PrintMesh? {
    val loops = shape.layers.flatMap { it.outlines }
    if (loops.isEmpty()) return null
    val minX = loops.minOf { it.lowest(0) }
    val maxX = loops.maxOf { it.highest(0) }
    val minY = loops.minOf { it.lowest(1) }
    val maxY = loops.maxOf { it.highest(1) }
    val builder = MeshBuilder((minX + maxX) / 2, (minY + maxY) / 2)
    val points = loops.sumOf { it.size / 2 }
    val drawnCount = (shape.layers.size.toLong() * maxPoints / points).toInt().coerceIn(1, shape.layers.size)
    val drawn = shape.thinnedTo(drawnCount).layers
    val drawnEnds = drawn.map(builder::add)
    // The printer counts its own layers, so for each of those, how many drawn ones are finished by then
    val layerEnds = IntArray(shape.layers.size) { index ->
        val finished = drawn.indexOfLast { it.top <= shape.layers[index].top + 1e-4f }
        if (finished < 0) 0 else drawnEnds[finished]
    }
    val nozzlePaths = shape.layers.map { layer ->
        layer.outlines.maxByOrNull { it.loopLength() }?.let(builder::toScene) ?: FloatArray(0)
    }
    val layerTops = FloatArray(shape.layers.size) { shape.layers[it].top }
    return builder.build(layerEnds, layerTops, maxX - minX, layerTops.max(), maxY - minY, nozzlePaths)
}

private fun FloatArray.lineLength(i: Int): Float {
    val next = (i + 2) % size
    return hypot(this[next] - this[i], this[next + 1] - this[i + 1])
}

private fun FloatArray.loopLength() = (indices step 2).sumOf { lineLength(it).toDouble() }.toFloat()

private fun FloatArray.lowest(axis: Int) = (axis until size step 2).minOf { this[it] }
private fun FloatArray.highest(axis: Int) = (axis until size step 2).maxOf { this[it] }

private class MeshBuilder(private val middleX: Float, private val middleY: Float) {
    private val positions = FloatList()
    private val normals = FloatList()
    private var indices = IntArray(1024)
    private var indexCount = 0

    /** Returns how many indices there are after this layer. */
    fun add(layer: PrintLayer): Int {
        for (loop in layer.outlines) addWall(layer, loop)
        addTop(layer)
        return indexCount
    }

    fun toScene(loop: FloatArray) = FloatArray(loop.size) { if (it % 2 == 0) loop[it] - middleX else middleY - loop[it] }

    fun build(
        layerEnds: IntArray,
        layerTops: FloatArray,
        width: Float,
        height: Float,
        depth: Float,
        nozzlePaths: List<FloatArray>,
    ) = PrintMesh(
        positions.toArray(), normals.toArray(), indices.copyOf(indexCount), layerEnds, layerTops,
        width, height, depth, nozzlePaths,
    )

    /** One upright rectangle for each line of the outline. */
    private fun addWall(layer: PrintLayer, loop: FloatArray) {
        val count = loop.size / 2
        fun x(i: Int) = loop[i % count * 2]
        fun y(i: Int) = loop[i % count * 2 + 1]

        // The slicer goes round holes and outsides in either direction, so look which side is solid.
        val side = if (isSolidOnLeft(layer, loop)) 1f else -1f
        val facingX = FloatArray(count)
        val facingY = FloatArray(count)
        for (i in 0 until count) {
            val length = hypot(x(i + 1) - x(i), y(i + 1) - y(i)).coerceAtLeast(1e-6f)
            facingX[i] = side * (y(i + 1) - y(i)) / length
            facingY[i] = -side * (x(i + 1) - x(i)) / length
        }

        fun addEdge(i: Int, corner: Int, neighbour: Int) {
            var nx = facingX[i]
            var ny = facingY[i]
            if (nx * facingX[neighbour] + ny * facingY[neighbour] > SMOOTH_TURN) {
                nx += facingX[neighbour]
                ny += facingY[neighbour]
                val length = hypot(nx, ny)
                nx /= length
                ny /= length
            }
            addCorner(x(corner), y(corner), layer.top - layer.height, nx, ny, -LAYER_ROUNDING)
            addCorner(x(corner), y(corner), layer.top, nx, ny, LAYER_ROUNDING)
        }
        for (i in 0 until count) {
            val first = positions.size / 3
            addEdge(i, i, (i + count - 1) % count)
            addEdge(i, i + 1, (i + 1) % count)
            // Triangles are only drawn when their corners go anticlockwise, seen from outside.
            if (side > 0) {
                addTriangle(first, first + 2, first + 3)
                addTriangle(first, first + 3, first + 1)
            } else {
                addTriangle(first, first + 3, first + 2)
                addTriangle(first, first + 1, first + 3)
            }
        }
    }

    /**
     * Fills the top of the layer.
     *
     * We cut it into strips at the height of every corner. Inside a strip no line starts or ends, so going from
     * left to right we alternate between outside and solid: between the first two lines is solid, between the
     * second and third is a hole or a gap, and so on. A strip that continues between the same two lines is
     * added to the one before it.
     */
    private fun addTop(layer: PrintLayer) {
        val edges = edgesOf(layer)
        val cuts = edges.flatMap { listOf(it.lowY, it.highY) }.distinct().sorted()
        val starting = edges.sortedBy { it.lowY }
        var next = 0
        val active = mutableListOf<Edge>()
        var open = emptyMap<Pair<Edge, Edge>, Float>()
        for ((low, high) in cuts.zipWithNext()) {
            active.removeAll { it.highY <= low }
            while (next < starting.size && starting[next].lowY <= low) active += starting[next++]
            val middle = (low + high) / 2
            active.sortBy { it.xAt(middle) }
            val pairs = (0 until active.size - 1 step 2).associate { i ->
                val pair = active[i] to active[i + 1]
                pair to (open[pair] ?: low)
            }
            for ((pair, from) in open) if (pair !in pairs) addStrip(pair, from, low, layer.top)
            open = pairs
        }
        for ((pair, from) in open) addStrip(pair, from, cuts.last(), layer.top)
    }

    private fun addStrip(sides: Pair<Edge, Edge>, low: Float, high: Float, top: Float) {
        val first = positions.size / 3
        for (y in listOf(low, high)) {
            addCorner(sides.first.xAt(y), y, top, 0f, 0f, 1f)
            addCorner(sides.second.xAt(y), y, top, 0f, 0f, 1f)
        }
        addTriangle(first, first + 1, first + 3)
        addTriangle(first, first + 3, first + 2)
    }

    private fun addCorner(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
        // From z up to y up. Turning the other axis around keeps the print from being mirrored.
        positions.add(x - middleX, z, middleY - y)
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        normals.add(nx / length, nz / length, -ny / length)
    }

    private fun addTriangle(a: Int, b: Int, c: Int) {
        if (indexCount + 3 > indices.size) indices = indices.copyOf(indices.size * 2)
        indices[indexCount++] = a
        indices[indexCount++] = b
        indices[indexCount++] = c
    }
}

/** Looks just left of the middle of the longest line, where there's the least chance of hitting another one. */
private fun isSolidOnLeft(layer: PrintLayer, loop: FloatArray): Boolean {
    val count = loop.size / 2
    fun length(i: Int): Float {
        val j = (i + 1) % count
        return hypot(loop[j * 2] - loop[i * 2], loop[j * 2 + 1] - loop[i * 2 + 1])
    }
    val i = (0 until count).maxBy(::length)
    val j = (i + 1) % count
    val step = 0.02f / length(i).coerceAtLeast(1e-6f)
    val x = (loop[i * 2] + loop[j * 2]) / 2 - (loop[j * 2 + 1] - loop[i * 2 + 1]) * step
    val y = (loop[i * 2 + 1] + loop[j * 2 + 1]) / 2 + (loop[j * 2] - loop[i * 2]) * step
    // Going left from a point, you cross an odd number of lines if it's inside.
    return edgesOf(layer).count { y >= it.lowY && y < it.highY && it.xAt(y) < x } % 2 == 1
}

/** A line of an outline that isn't level, from its lower to its higher end. */
private class Edge(val lowX: Float, val lowY: Float, val highX: Float, val highY: Float) {
    fun xAt(y: Float) = lowX + (highX - lowX) * ((y - lowY) / (highY - lowY))
}

private fun edgesOf(layer: PrintLayer): List<Edge> = layer.outlines.flatMap { loop ->
    val count = loop.size / 2
    (0 until count).mapNotNull { i ->
        val j = (i + 1) % count
        val ax = loop[i * 2]
        val ay = loop[i * 2 + 1]
        val bx = loop[j * 2]
        val by = loop[j * 2 + 1]
        when {
            ay < by -> Edge(ax, ay, bx, by)
            ay > by -> Edge(bx, by, ax, ay)
            else -> null
        }
    }
}

private class FloatList {
    private var values = FloatArray(3072)
    var size = 0
        private set

    fun add(a: Float, b: Float, c: Float) {
        if (size + 3 > values.size) values = values.copyOf(values.size * 2)
        values[size++] = a
        values[size++] = b
        values[size++] = c
    }

    fun toArray() = values.copyOf(size)
}
