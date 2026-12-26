package com.dmballesteros.dmbhandy.ui.workshop

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

// The moving pictures in the panels. All sizes are pixels of the design: the panels make those the right size.

private val TILE = Color(0xFF20252A)
private val WATER = Color(0xFF8FD3F4)

/** 0 is cold grey, 1 is glowing orange. */
private fun heat(warmth: Float, alpha: Float = 1f) =
    Color(mix(143f, 255f, warmth) / 255, mix(163f, 150f, warmth) / 255, mix(176f, 40f, warmth) / 255, alpha.coerceIn(0f, 1f))

private fun DrawScope.line(color: Color, width: Float, from: Offset, to: Offset) = drawLine(color, from, to, width, StrokeCap.Round)

private fun DrawScope.line(color: Color, width: Float, points: List<Offset>) {
    val path = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.roundBox(color: Color, x: Float, y: Float, width: Float, height: Float, radius: Float) =
    drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(radius))

private inline fun DrawScope.tile(draw: DrawScope.() -> Unit) {
    roundBox(TILE, 0f, 0f, size.width, size.height, 16f)
    val edge = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(16f))) }
    clipPath(edge) { draw() }
}

/** Heat fills the tile like molten plastic. [time] is in seconds. */
internal fun DrawScope.drawHeat(warmth: Float, isBed: Boolean, time: Float) = tile {
    val (w, h) = size
    val level = h - h * 0.88f * warmth
    val waves = 1.5f + 3 * warmth
    val speed = if (isBed) 1.1f else 1.9f
    fun wave(shift: Float, up: Float) = generateSequence(-4f) { it + 4 }.takeWhile { it <= w + 4 }
        .map { x -> Offset(x, level - up + sin(x * (if (isBed) 0.035f else 0.055f) + time * speed + shift) * waves) }.toList()
    fun fill(shift: Float, up: Float, color: Color) {
        val path = Path().apply {
            moveTo(-4f, h)
            for (p in wave(shift, up)) lineTo(p.x, p.y)
            lineTo(w + 4, h)
            close()
        }
        drawPath(path, color)
    }
    fill(1.8f, 5f, Color(if (isBed) 0xFF59301C else 0xFF653013))
    fill(0f, 0f, Color(if (isBed) 0xFF74391A else 0xFF8A3C10))
    line(heat(warmth, 0.35f + 0.65f * warmth), 2.5f, wave(0f, 0f))
    for (i in 0 until 6) {
        val t = (time * (if (isBed) 0.16f else 0.28f) + i * 0.29f) % 1
        val center = Offset(w * (0.12f + 0.155f * i) + sin(time + i) * 3, mix(h, level + 6, t))
        drawCircle(Color(1f, 0.745f, 0.392f, 0.5f * warmth * sin(t * PI.toFloat())), (1.5f + i % 3) * (1 - t * 0.3f), center)
    }
}

/** The drop fills up as the air gets wetter, and beads run down the tile. Dry air leaves it nearly empty. */
internal fun DrawScope.drawHumidity(wetness: Float, time: Float) = tile {
    val (w, h) = size
    for (i in 0 until 12) {
        val alpha = (wetness * 13 - i).coerceIn(0f, 1f) * 0.42f
        if (alpha == 0f) continue
        val x = 8 + (i * 61) % (w - 16)
        val y = (time * (7 + i % 4 * 4) + i * 37) % (h + 20) - 10
        line(WATER.copy(alpha = alpha * 0.35f), 1.4f, Offset(x, y - 9), Offset(x, y))
        drawCircle(WATER.copy(alpha = alpha), 1.8f + i % 3 * 0.7f, Offset(x, y))
    }
    translate(32f, h / 2 + sin(time * 1.3f) * 1.2f) {
        val drop = Path().apply {
            moveTo(0f, -25f)
            cubicTo(5f, -15f, 17f, -4f, 17f, 8f)
            cubicTo(17f, 17.4f, 9.4f, 25f, 0f, 25f)
            cubicTo(-9.4f, 25f, -17f, 17.4f, -17f, 8f)
            cubicTo(-17f, -4f, -5f, -15f, 0f, -25f)
            close()
        }
        drawPath(drop, Color(0xFF15181B))
        clipPath(drop) {
            val top = 25 - 50 * mix(0.14f, 0.92f, wetness)
            for ((shift, up, color) in listOf(Triple(0.9f, 2f, Color(0xFF3F7F9E)), Triple(0f, 0f, WATER))) {
                val water = Path().apply {
                    moveTo(-20f, 28f)
                    for (x in -20..20 step 2) lineTo(x.toFloat(), top - up + sin(x * 0.2f + time * 2.2f + shift * 2) * (0.8f + 1.6f * wetness))
                    lineTo(20f, 28f)
                    close()
                }
                drawPath(water, color)
            }
        }
        drawPath(drop, WATER, style = Stroke(2f))
    }
}

/** The thermometer follows the air inside the AMS, with warm air drifting up beside it. */
internal fun DrawScope.drawAir(degrees: Float, time: Float) = tile {
    val (w, h) = size
    val warmth = (degrees / 60).coerceIn(0f, 1f)
    val x = 30f
    val top = 12f
    val end = h - 20
    val level = mix(end, top + 5, warmth)
    for (i in 0 until 2) {
        val t = (time * 0.28f + i * 0.37f) % 1
        val middle = w - 30 + 24 * (i + 0.5f) / 2
        val from = h - 10 - 46 * t
        line(
            heat(warmth * 0.6f, sin(t * PI.toFloat()) * warmth * 0.6f), 2f,
            List(11) { j -> Offset(middle + sin(j * 0.75f + time * 1.9f + i) * 2.6f, from - j * 46 * 0.045f) },
        )
    }
    val glow = 0.45f * warmth * (0.8f + 0.2f * sin(time * 2))
    drawCircle(Brush.radialGradient(listOf(Color(1f, 0.745f, 0.353f, glow), Color(1f, 0.47f, 0.118f, 0f)), Offset(x, end), 22f), 22f, Offset(x, end))
    val glass = Color(0xFF46515A)
    roundBox(glass, x - 6, top, 12f, end - top + 4, 6f)
    drawCircle(glass, 10f, Offset(x, end))
    roundBox(heat(warmth), x - 2.5f, level, 5f, end - level, 2.5f)
    drawCircle(heat(warmth), 6.5f, Offset(x, end))
    for (i in 0 until 4) line(Color(0xFF7C8790), 1.5f, Offset(x + 10, top + 7 + i * 9), Offset(x + if (i % 2 == 1) 13 else 15, top + 7 + i * 9))
}

/** The spools of an AMS. The one in use turns. [turn] is how long it has turned, in seconds. */
internal fun DrawScope.drawSpools(spools: List<SpoolLook>, turn: Float) {
    val y = 76f
    spools.forEachIndexed { i, spool ->
        val x = size.width * (i + 0.5f) / spools.size
        val center = Offset(x, y)
        if (spool.isActive && spools.size > 1) {
            roundBox(Color(0xFF2B3238), x - 42, 0f, 84f, 110f, 14f)
            drawRoundRect(Color(0xFFFFB23E), Offset(x - 41, 1f), Size(82f, 108f), CornerRadius(13f), Stroke(2f))
        }
        if (spool.color == null) {
            drawCircle(Color(0xFF7C8790), 27f, center, style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))))
            return@forEachIndexed
        }
        val color = Color(spool.color)
        val radius = mix(13f, 25f, 0.6f) // The printer doesn't tell us how much is left.
        drawCircle(Color(0xFF46515A), 28f, center)
        drawCircle(color, radius, center)
        val ring = if (color.luminance() < 0.12f) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.25f)
        var r = 13f
        while (r < radius) {
            drawCircle(ring, r, center, style = Stroke(1f))
            r += 3.5f
        }
        drawCircle(Color(0xFF6B7781), 10f, center)
        for (j in 0 until 3) rotate(j * 120f - if (spool.isActive) turn * 92 else 0f, center) {
            roundBox(Color(0x8015181B), x + 12, y - 2, max(0f, 15f), 4f, 2f)
        }
        drawCircle(Color(0xFF15181B), 4.5f, center)
    }
}
