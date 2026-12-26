package com.dmballesteros.dmbhandy.ui.workshop

// Up close, the edges of the printer and its AMS light up. Each has the colour of the line to its panel.

internal val PRINTER_OUTLINE = rgb(0xFFB23E)
internal val AMS_OUTLINE = rgb(0x4DA6FF)

private const val OUTLINE_WIDTH = 0.5f

/** The edges of the printer itself, as lines through the room. The bed of an open printer moves, so it has its own. */
internal fun printerEdges(isOpen: Boolean): List<List<Point3>> = if (isOpen) {
    val frame = listOf(-19f to 8f, -19f to 43.5f, 19f to 43.5f, 19f to 8f, 15.4f to 8f, 15.4f to 41f, -15.4f to 41f, -15.4f to 8f)
    prism(frame.map { (x, z) -> Point3(x, -8f, z) }, Point3(0f, 5f, 0f)) +
        boxEdges(-19f, 19f, -12f, -2f, 0.8f, 8f) + boxEdges(-10f, 10f, -16f, 18f, 0.8f, 7f)
} else {
    boxEdges(-19.5f, 19.5f, -19.5f, 19.5f, 0f, 46f)
}

internal fun openBedEdges(): List<List<Point3>> = boxEdges(-13f, 13f, -13f, 13f, -1.6f, 0f)

internal fun amsEdges(isLite: Boolean): List<List<Point3>> = if (isLite) {
    val x = LITE_X
    val rims = spoolPlaces(isLite = true).flatMap { at -> listOf(-SPOOL_RIM, SPOOL_RIM).map { circle(at + Point3(it, 0f, 0f), 9.8f) } }
    val holders = listOf(-5.4f, 5.4f).flatMap { boxEdges(x + it - 3.4f, x + it + 3.4f, 1f, 7f, 23f, 33f) }
    val arm = listOf(-2.6f, 2.6f).map { side -> closed(liteArm().map { (y, z) -> Point3(x + side, y, z) }) }
    rims + holders + arm + boxEdges(x - 9, x + 9, -13f, -9f, 0f, 1.6f) + boxEdges(x - 2, x + 2, -13f, 14f, 0f, 1.6f)
} else {
    val a = -18.4f
    val b = 18.4f
    val lid = amsLid()
    val sides = listOf(a, b).map { x -> closed(listOf(Point3(x, -14f, AMS_BOTTOM), Point3(x, 14f, AMS_BOTTOM)) + lid.map { (y, z) -> Point3(x, y, z) }) }
    // Across: the bottom, where the lid starts, and the top of the lid
    val across = listOf(-14f to AMS_BOTTOM, 14f to AMS_BOTTOM, lid.first(), lid.last(), lid.maxBy { it.second })
    sides + across.map { (y, z) -> listOf(Point3(a, y, z), Point3(b, y, z)) }
}

/** Gives [edges] some thickness, in one colour. */
internal fun outline(edges: List<List<Point3>>, color: Int) = ColorMesh().apply {
    for (line in edges) for ((a, b) in line.zipWithNext()) {
        // A little longer on both sides, so that corners are closed
        val more = (b - a).toLength1() * (OUTLINE_WIDTH / 2)
        tube(listOf(a - more, b + more), OUTLINE_WIDTH, color, dark = color)
    }
}

private fun closed(corners: List<Point3>) = corners + corners.first()

private fun circle(middle: Point3, radius: Float) =
    closed(List(28) { i -> onCircle(middle.x, middle.y, middle.z, radius, i * 2 * Math.PI.toFloat() / 28) })

/** A flat shape, the same shape again [away] from it, and the edges between their corners. */
private fun prism(corners: List<Point3>, away: Point3) =
    listOf(closed(corners), closed(corners.map { it + away })) + corners.map { listOf(it, it + away) }

private fun boxEdges(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float) =
    prism(listOf(Point3(x0, y0, z0), Point3(x1, y0, z0), Point3(x1, y0, z1), Point3(x0, y0, z1)), Point3(0f, y1 - y0, 0f))
