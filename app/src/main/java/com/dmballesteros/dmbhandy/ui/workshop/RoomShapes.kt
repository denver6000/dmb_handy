package com.dmballesteros.dmbhandy.ui.workshop

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

// The shapes of the approved design. Printers are drawn around 0, 0, 0 and then moved to their spot.

private val WOOD = Triple(rgb(0xC49A68), rgb(0x9A7447), rgb(0x7C5C37))
private val FRAME = rgb(0x20262B)
private val AMBER = rgb(0xFFB23E)
private val SHADOW = rgb(0x000000, 0.28f)

/** What stands in an AMS. A slot without a colour is empty. */
data class AmsLook(val slots: List<Int?>, val active: Int?, val isLite: Boolean)

/** Solid shapes, and the see-through ones that have to be drawn after them. */
internal class Shapes(val solid: ColorMesh = ColorMesh(), val glass: ColorMesh = ColorMesh())

internal val WALL = rgb(0x2F373E)

internal fun roomShapes(levels: Int) = Shapes().apply {
    solid.front(-3000f, 3000f, -1f, -2000f, 3000f, rgb(0x2A3137))
    solid.front(-400f, 400f, 0f, 0f, 400f, WALL)
    solid.flat(-400f, 400f, 0f, 330f, 0f, rgb(0x1C2125))

    val hole = WALL.mixedWith(rgb(0x0B0E10), 0.45f)
    for (column in -7..7) for (row in 0 until 16 + (levels - 2) * 9) {
        solid.shape(hole, List(6) { i -> (i * PI / 3).toFloat().let { Point3(column * 8 + 0.46f * cos(it), 0.2f, 84 + row * 8 + 0.46f * sin(it)) } })
    }

    // Bench with drawers
    val (top, face, side) = WOOD
    glass.flat(-60f, 60f, 6f, 56f, 0.2f, rgb(0x000000, 0.35f))
    for (x in listOf(-58f, 53f)) solid.box(x, x + 5, 48f, 54f, 0f, 70f, rgb(0x59636C), rgb(0x4A555E), rgb(0x39424A))
    solid.box(-50f, 50f, 8f, 48f, 14f, 70f, rgb(0x333C43), rgb(0x333C43), rgb(0x262D33))
    for (x in listOf(-49f, 1f)) for (z in listOf(16f, 34f, 52f)) {
        solid.front(x, x + 48, 48.2f, z, z + 16, rgb(0x3D474F))
        solid.frontEdges(x, x + 48, 48.3f, z, z + 16, 0.35f, rgb(0x262D33))
        solid.front(x + 19, x + 29, 48.5f, z + 10.65f, z + 11.35f, rgb(0xA9B2BA))
    }
    solid.box(-64f, 64f, 2f, 58f, 70f, 75f, top, face, side)
    for (level in 1 until levels) solid.box(-62f, 62f, 1f, 50f, level * 75f + 71.5f, level * 75f + 75f, top, face, side)
}

/** A dashed box, and a plus where a printer can still go. */
internal fun freeSpotShapes(hasPlus: Boolean = true) = Shapes().apply {
    val line = rgb(0xECF2F6, 0.5f)
    glass.flat(-19.5f, 19.5f, -19.5f, 19.5f, 0.2f, rgb(0xFFFFFF, 0.07f))
    glass.front(-19.5f, 19.5f, 19.5f, 0f, 46f, rgb(0xFFFFFF, 0.04f))
    fun dashes(length: Float, draw: (from: Float, to: Float) -> Unit) {
        var at = 0f
        while (at < length) {
            draw(at, minOf(at + 1.6f, length))
            at += 3.2f
        }
    }
    dashes(39f) { a, b ->
        for (z in listOf(0f, 45.6f)) glass.front(a - 19.5f, b - 19.5f, 19.6f, z, z + 0.4f, line)
        glass.flat(a - 19.5f, b - 19.5f, -19.5f, -19.1f, 0.3f, line)
        for (x in listOf(-19.5f, 19.1f)) glass.flat(x, x + 0.4f, a - 19.5f, b - 19.5f, 0.3f, line)
    }
    dashes(46f) { a, b -> for (x in listOf(-19.5f, 19.1f)) glass.front(x, x + 0.4f, 19.6f, a, b, line) }
    if (!hasPlus) return@apply
    solid.front(-5f, 5f, 19.7f, 24.6f, 25.4f, rgb(0xF1F3F4))
    solid.front(-0.4f, 0.4f, 19.7f, 20f, 30f, rgb(0xF1F3F4))
}

// ── A printer with a case, such as a P1S ─────────────────────────────────────────────────────────

/** The nozzle of a closed printer stays at this height, and the bed goes down as the print grows. */
internal const val CLOSED_NOZZLE = 31f

internal fun closedPrinterShapes(isLit: Boolean, isOnline: Boolean) = Shapes().apply {
    val a = -19.5f
    val b = 19.5f
    glass.flat(a - 1.5f, b + 1.5f, a, b + 3, 0.1f, SHADOW)
    solid.front(a, b, a + 1, 0f, 46f, rgb(if (isLit) 0x66727C else 0x171B1E))
    for (x in listOf(a + 0.5f, b - 0.5f)) solid.wall(x, a, b, 0f, 46f, rgb(if (isLit) 0x4F5962 else 0x121517))
    solid.flat(a, b, a, b, 1f, rgb(if (isLit) 0x39424A else 0x0E1113))
    if (isLit) solid.front(a + 4, b - 4, a + 1.5f, 41.6f, 42.4f, rgb(0xFFFFFF))

    for (x in listOf(a, b)) solid.wall(x, a, b, 0f, 46f, rgb(0x3A434A))
    solid.front(a, b, a, 0f, 46f, rgb(0x3A434A))
    solid.front(a, b, b, 40f, 46f, FRAME)
    solid.front(a, b, b, 0f, 4f, FRAME)
    solid.front(a, a + 2.6f, b, 0f, 46f, FRAME)
    solid.front(b - 2.6f, b, b, 0f, 46f, FRAME)
    solid.frontEdges(a, b, b + 0.1f, 0f, 46f, 0.25f, rgb(0x4A555E))
    solid.frontEdges(a + 2.6f, b - 2.6f, b + 0.1f, 4f, 40f, 0.25f, rgb(0x4A555E))
    solid.front(b - 5, b - 4.2f, b + 0.2f, 18f, 26f, rgb(0x8E99A1))
    solid.front(a + 3, a + 12, b + 0.2f, 41.3f, 44.7f, if (isOnline) AMBER else rgb(0x0E1113))

    glass.flat(a, b, a, b, 46f, if (isLit) rgb(0x96A6B2, 0.35f) else rgb(0x465058, 0.6f))
    solid.flatEdges(a, b, a, b, 46.05f, 0.25f, rgb(0x4A555E))
    glass.front(a + 2.6f, b - 2.6f, b, 4f, 40f, rgb(0xBED2E0, 0.07f))
    glass.shape(
        rgb(0xFFFFFF, 0.06f), Point3(a + 7, b + 0.05f, 40f), Point3(a + 13, b + 0.05f, 40f), Point3(a + 6, b + 0.05f, 4f),
        Point3(a + 2.6f, b + 0.05f, 4f), Point3(a + 2.6f, b + 0.05f, 16f),
    )
}

/** Its upper side is at height 0. */
internal fun closedBedShapes(isLit: Boolean) = Shapes().apply {
    solid.box(-13f, 13f, -13f, 13f, -1.2f, 0f, rgb(if (isLit) 0x2A3137 else 0x1D2226), rgb(0x101417), rgb(0x0D1012))
}

/** The bar that the tool head runs along. Height 0 is the tip of the nozzle. */
internal fun closedBarShapes() = Shapes().apply {
    solid.box(-18.5f, 18.5f, -1f, 1f, 5f, 7f, rgb(0xA9B2BA), rgb(0x7C8790), rgb(0x59636C))
}

/** The tip of the nozzle is at 0, 0, 0. */
internal fun closedToolShapes(isLit: Boolean) = Shapes().apply {
    nozzle()
    solid.box(-3f, 3f, -2.5f, 2.5f, 2.4f, 9f, rgb(0xF6F8F9), rgb(if (isLit) 0xDDE3E7 else 0x59636C), rgb(0x8E99A1))
}

private fun Shapes.nozzle() {
    val brass = rgb(0xD8A24A)
    solid.shape(brass, Point3(-0.4f, 0f, 0f), Point3(0.4f, 0f, 0f), Point3(1.6f, 0f, 2.4f), Point3(-1.6f, 0f, 2.4f))
    solid.shape(brass, Point3(0f, -0.4f, 0f), Point3(0f, 0.4f, 0f), Point3(0f, 1.6f, 2.4f), Point3(0f, -1.6f, 2.4f))
}

// ── An open printer, such as an A1 ───────────────────────────────────────────────────────────────

/** Its bed only slides back and forth, at this height. The nozzle goes up as the print grows. */
internal const val OPEN_BED = 10.5f

internal fun openPrinterShapes(isLit: Boolean, isOnline: Boolean) = Shapes().apply {
    val g = lightOf(isLit)
    glass.flat(-19f, 19f, -17f, 20f, 0.1f, SHADOW)
    solid.box(-19f, 19f, -12f, -2f, 0.8f, 8f, g(0xC4CBD0), g(0xA9B2BA), g(0x8E99A1))
    solid.box(-10f, 10f, -16f, 18f, 0.8f, 7f, g(0xB4BDC4), g(0x8E99A1), g(0x7C8790))
    for (x in listOf(-17.2f, 17.2f)) solid.box(x - 1.8f, x + 1.8f, -8f, -3f, 8f, 41f, g(0xDDE3E7), g(0xC4CBD0), g(0xA9B2BA))
    solid.box(-19f, 19f, -8f, -3f, 41f, 43.5f, g(0xE9EDF0), g(0xD5DBDF), g(0xA9B2BA))
    solid.box(11f, 18.5f, 9f, 11f, 2f, 9.5f, rgb(0x333C43), FRAME, FRAME)
    solid.front(11.8f, 17.7f, 11.1f, 3f, 8.7f, if (isOnline) AMBER else rgb(0x0E1113))
}

internal fun openBedShapes(isLit: Boolean) = Shapes().apply {
    val g = lightOf(isLit)
    solid.box(-13f, 13f, -13f, 13f, -1.6f, 0f, g(0x4A555E), g(0x333C43), g(0x262D33))
}

internal fun openBarShapes(isLit: Boolean) = Shapes().apply {
    val g = lightOf(isLit)
    solid.box(-18.5f, 18.5f, -3f, -0.5f, 4.5f, 7.5f, g(0x59636C), g(0x434D55), g(0x333C43))
}

/** The tip of the nozzle is at 0, 0, 0, which is 5 cm in front of the bar's middle. */
internal fun openToolShapes(isLit: Boolean) = Shapes().apply {
    val g = lightOf(isLit)
    nozzle()
    solid.box(-3f, 3f, -5.5f, 2.5f, 2.4f, 11f, g(0xF6F8F9), g(0xDDE3E7), g(0xA9B2BA))
}

private fun lightOf(isLit: Boolean): (Int) -> Int = { shade(rgb(it), if (isLit) 1f else 0.6f) }

// ── The AMS ──────────────────────────────────────────────────────────────────────────────────────

/** Where the middle of each spool is, seen from the printer. */
internal fun spoolPlaces(isLite: Boolean): List<Point3> = if (isLite) {
    listOf(-1f to -9f, 1f to -9f, -1f to 13f, 1f to 13f).map { (s, y) -> Point3(LITE_X + s * 7.6f, y, if (y < 0) 23.5f else 11.5f) }
} else {
    List(4) { Point3(-13.2f + it * 8.8f, 0f, 46.6f + 11) }
}

private const val SPOOL_WIDTH = 6.6f

/** From the middle of a spool to its outer side. */
internal const val SPOOL_RIM = SPOOL_WIDTH / 2 + 0.3f

internal const val AMS_BOTTOM = 46.6f

/** The closed AMS's lid seen from its side, from front to back, as y and z. */
internal fun amsLid(): List<Pair<Float, Float>> =
    listOf(14f to 9f, 13.6f to 13f, 11.6f to 17f, 8f to 20f, 3f to 21.6f, -6f to 22f, -11f to 20.6f, -14f to 17f, -14f to 9f)
        .map { (y, up) -> y to AMS_BOTTOM + up }

/** The arm of an AMS lite seen from its side, as y and z: a bar with round ends. */
internal fun liteArm(): List<Pair<Float, Float>> {
    val tilt = atan2(12f, -22f)
    val half = PI.toFloat() / 2
    return List(11) { i -> (tilt + half + i * PI.toFloat() / 10).let { 13 + 5 * cos(it) to 11.5f + 5 * sin(it) } } +
        List(11) { i -> (tilt - half + i * PI.toFloat() / 10).let { -9 + 5 * cos(it) to 23.5f + 5 * sin(it) } }
}

/** A spool with its middle at [at], without the spokes, which turn. */
private fun ColorMesh.spool(at: Point3, filament: Int?) {
    val (x, y, z) = at
    val half = SPOOL_WIDTH / 2
    if (filament != null) roll(x - half + 0.4f, x + half - 0.4f, y, z, 8.6f, filament, hasLines = true)
    else roll(x - half + 0.4f, x + half - 0.4f, y, z, 4f, rgb(0x59636C))
    roll(x - half - 0.3f, x - half + 0.4f, y, z, 9.8f, rgb(0xA9B2BA))
    roll(x + half - 0.4f, x + half + 0.3f, y, z, 9.8f, rgb(0xA9B2BA))
    for (s in listOf(-1f, 1f)) {
        val inside = x + s * (half - 0.4f)
        val outside = x + s * (half + 0.3f)
        disc(inside, y, z, 9.8f, rgb(0x59636C))
        disc(outside, y, z, 9.8f, rgb(0x7C8790))
        if (filament != null) disc(outside + s * 0.05f, y, z, 8.2f, shade(filament, 0.72f))
        disc(outside + s * 0.15f, y, z, 3f, rgb(0xA9B2BA))
        disc(outside + s * 0.2f, y, z, 2.7f, FRAME)
    }
}

/** The spokes on both sides of a spool, around 0, 0, 0. */
internal fun spokeShapes() = Shapes().apply {
    for (s in listOf(-1f, 1f)) for (i in 0..2) {
        val x = s * (SPOOL_WIDTH / 2 + 0.4f)
        val angle = i * 2 * PI.toFloat() / 3
        val along = Point3(0f, cos(angle), sin(angle))
        val out = Point3(0f, -sin(angle), cos(angle)) * 0.25f
        val from = Point3(x, 0f, 0f) + along * 3f
        val to = Point3(x, 0f, 0f) + along * 8.6f
        solid.shape(rgb(0xA9B2BA), from - out, from + out, to + out, to - out)
    }
}

/** The closed AMS on top of a printer: four spools side by side under a smoky lid. */
internal fun amsBoxShapes(ams: AmsLook) = Shapes().apply {
    val z = AMS_BOTTOM
    val a = -18.4f
    val b = 18.4f
    solid.front(a, b, -14f, z, z + 18, rgb(0x1D2226))
    solid.flat(a, b, -14f, 14f, z + 1, rgb(0x15181B))
    spoolPlaces(isLite = false).forEachIndexed { i, at -> solid.spool(at, ams.slots.getOrNull(i)) }
    for (x in listOf(a, b)) solid.wall(x, -14f, 14f, z, z + 9, rgb(0x333C43))
    solid.front(a, b, 14f, z, z + 9, rgb(0x434D55))
    solid.frontEdges(a, b, 14.05f, z, z + 9, 0.25f, rgb(0x59636C))
    for (i in 0..3) {
        val c = -13.2f + i * 8.8f
        solid.front(c - 2.4f, c + 2.4f, 14.1f, z + 3.4f, z + 5.2f, if (ams.active == i) AMBER else FRAME)
    }
    val lid = amsLid()
    for (x in listOf(a, b)) glass.shape(rgb(0x96AAB8, 0.2f), lid.map { (y, up) -> Point3(x, y, up) })
    listOf(0.07f, 0.1f, 0.16f, 0.2f, 0.16f, 0.12f).forEachIndexed { i, alpha ->
        val (y0, z0) = lid[i]
        val (y1, z1) = lid[i + 1]
        glass.shape(rgb(0xBED2E0, alpha), Point3(a, y0, z0), Point3(b, y0, z0), Point3(b, y1, z1), Point3(a, y1, z1))
    }
    solid.front(a, b, 14.05f, z + 8.8f, z + 9.1f, rgb(0x8E99A1))
    glass.shape(
        rgb(0xFFFFFF, 0.1f),
        Point3(a + 4, lid[1].first, lid[1].second), Point3(a + 9, lid[1].first, lid[1].second),
        Point3(a + 12, lid[3].first, lid[3].second), Point3(a + 7, lid[3].first, lid[3].second),
    )
}

/** The open AMS lite beside a printer: two spools low in front and two higher behind, on a slanted arm. */
internal fun amsLiteShapes(ams: AmsLook) = Shapes().apply {
    val x = LITE_X
    glass.flat(x - 11, x + 11, -18f, 23f, 0.1f, SHADOW)
    spoolPlaces(isLite = true).forEachIndexed { i, at -> solid.spool(at, ams.slots.getOrNull(i)) }
    for (s in listOf(-1f, 1f)) {
        val c = x + s * 5.4f
        solid.box(c - 3.4f, c + 3.4f, 1f, 7f, 23f, 33f, rgb(0x59636C), rgb(0x434D55), rgb(0x333C43))
        for (k in listOf(-1.6f, 1.6f)) solid.front(c + k - 0.8f, c + k + 0.8f, 7.1f, 24.4f, 26f, rgb(0xFFC73E))
    }
    solid.box(x - 9, x + 9, -13f, -9f, 0f, 1.6f, rgb(0x333C43), rgb(0x262D33), FRAME)
    solid.box(x - 2, x + 2, -13f, 14f, 0f, 1.6f, rgb(0x333C43), rgb(0x262D33), FRAME)
    solid.shape(rgb(0x39424A), Point3(x - 3.4f, -9f, 1f), Point3(x + 3.4f, -9f, 1f), Point3(x + 1.8f, -1f, 19f), Point3(x - 1.8f, -1f, 19f))

    // The arm, given some width
    val outline = liteArm()
    outline.forEachIndexed { i, (y0, z0) ->
        val (y1, z1) = outline[(i + 1) % outline.size]
        val light = 0.62f + 0.38f * max(0f, (y0 - y1) / hypot(z1 - z0, y0 - y1).coerceAtLeast(1e-4f))
        solid.shape(shade(rgb(0xE9EDF0), light), Point3(x - 2.6f, y0, z0), Point3(x + 2.6f, y0, z0), Point3(x + 2.6f, y1, z1), Point3(x - 2.6f, y1, z1))
    }
    for (side in listOf(-2.6f, 2.6f)) solid.shape(rgb(0xC4CBD0), outline.map { (y, z) -> Point3(x + side, y, z) })
}

/** The four tubes from an AMS lite to the tool head, which is at [head]. The one in use has the filament's colour. */
internal fun tubeShapes(ams: AmsLook, head: Point3) = Shapes().apply {
    for (i in 0..3) {
        val from = Point3(LITE_X + listOf(-7f, 3.8f, -3.8f, 7f)[i], 4f, 33f)
        val top = 55f + i
        val b = Point3(from.x - 2, from.y, top)
        val c = Point3(head.x + 8, head.y, top + 2)
        val d = Point3(head.x + (i - 1.5f) * 0.7f, head.y, head.z)
        val line = List(15) { step ->
            val t = step / 14f
            val u = 1 - t
            from * (u * u * u) + b * (3 * u * u * t) + c * (3 * u * t * t) + d * (t * t * t)
        }
        val color = ams.slots.getOrNull(i)
        if (i == ams.active && color != null) solid.tube(line, 0.7f, shade(color, 1f)) else solid.tube(line, 0.4f, rgb(0x969EA4))
    }
}
