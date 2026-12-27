package com.dmballesteros.dmbhandy.ui.workshop

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import com.dmballesteros.dmbhandy.ui.printer.PrintViewState
import com.dmballesteros.dmbhandy.data.printer.PrintCommand
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Pause, Stop and Light are thick keys on the lower part of the print card, and its progress bar is also the layer slider.
// The keys have a place in the room in cm, and are drawn with the same camera, so they turn along with the card.

/** An upright surface: u to the right, v down and n out of it, all in cm. */
internal class Face(val corner: Point3, val across: Point3) {
    val down = Point3(0f, 0f, -1f)
    val out = across cross down

    fun at(u: Float, v: Float, n: Float = 0f) = corner + across * u + down * v + out * n
}

/** A part of a [Face]. */
internal data class Area(val left: Float, val right: Float, val top: Float, val bottom: Float)

/** Where things are on the print card seen from the printer, in design pixels. */
internal const val BAR_MIDDLE = 200f
internal const val BAR_LEFT = 24f
internal const val BAR_RIGHT = PANEL_WIDTH - 24
internal val SMALL_BUTTON = Area(222f, 326f, 218f, 256f)

private const val KEY_THICK = 2.2f
private const val KEY_GAP = 10f
private const val KEY_EDGE = 16f
private const val KEY_WIDTH = (PANEL_WIDTH - 2 * KEY_EDGE - 2 * KEY_GAP) / 3

/** The keys from left to right, in cm on the card. */
internal val KEYS = List(3) { i ->
    val left = KEY_EDGE + i * (KEY_WIDTH + KEY_GAP)
    Area(left * PANEL_CM, (left + KEY_WIDTH) * PANEL_CM, (PRINT_PANEL_HEIGHT - KEY_EDGE - 96) * PANEL_CM, (PRINT_PANEL_HEIGHT - KEY_EDGE) * PANEL_CM)
}

internal val Panel.face get() = Face(topLeft, across)

/** The size of the cards next to the large video. */
private const val FLAT_PANEL = 0.514f

/** The cards next to a large video, with a camera straight in front of them that looking around doesn't move. */
internal class BesideVideo(val camera: RoomCamera, val print: Panel, val ams: Panel?)

/** [below] is where the cards start, in pixels. */
internal fun besideVideo(width: Float, height: Float, scale: Float, below: Float, amsHeight: Float?): BesideVideo {
    val step = FLAT_PANEL / PANEL_CM * scale // pixels for 1 cm
    val away = 90f
    // In front of the print card, and a little above its keys to see their top sides
    val middle = 12 + FLAT_PANEL * PANEL_WIDTH / 2
    val up = KEYS[0].top - 14
    val camera = RoomCamera(
        Point3(0f, away, 0f), Point3(0f, -1f, 0f), Point3(1f, 0f, 0f), Point3(0f, 0f, 1f), away * step, middle * scale, below + up * step, width, height, scale,
    )
    fun panel(left: Float, height: Float) = Panel(Point3((left - middle) * scale / step, 0f, up), Point3(1f, 0f, 0f), height)
    return BesideVideo(camera, panel(12f, PRINT_PANEL_HEIGHT), amsHeight?.let { panel(198f, it) })
}

/** Which layer belongs to the screen's [x] on the bar, when [matrix] puts the card on the screen. */
internal fun layerAt(matrix: FloatArray, scale: Float, x: Float, layers: Int): Int {
    // The matrix gives the screen's x for a point on the card. This is that sum solved the other way around.
    val y = BAR_MIDDLE * scale
    val onCard = (x * (matrix[7] * y + matrix[8]) - matrix[1] * y - matrix[2]) / (matrix[0] - x * matrix[6]) / scale
    return 1 + ((onCard - BAR_LEFT) / (BAR_RIGHT - BAR_LEFT) * (layers - 1)).roundToInt().coerceIn(0, (layers - 1).coerceAtLeast(0))
}

private fun RoomCamera.cornersOf(face: Face, area: Area, n: Float = 0f): List<Offset>? =
    listOf(area.left to area.top, area.right to area.top, area.left to area.bottom, area.right to area.bottom)
        .map { (u, v) -> project(face.at(u, v, n))?.let { Offset(it.first, it.second) } ?: return null }

/** How far a key sinks into the card when it's pressed. */
private const val PRESSED = -1.7f

/** What it says below the progress bar. */
internal fun PrinterPage.layerMessage(shownLayer: Int?): String = when {
    print is PrintViewState.Loading -> print.message
    print is PrintViewState.Failed -> print.reason
    shownLayer != null -> "Layer $shownLayer of $layers"
    isPrinting -> "Layer $layer of $layers"
    else -> "Nothing is printing"
}

/** While asking whether to stop. This covers the Stop key, so tapping that twice by accident doesn't stop anything. */
internal val KEEP_KEY = KEYS[0].copy(right = KEYS[1].right)

private class CardKey(val area: Area, val sign: Sign, val name: String, val look: KeyLook, val label: String = name, val onPress: () -> Unit)

/** Draws the keys on the [card], and lets you press them. [swipe] turns the card, which also works from a key. */
@Composable
internal fun CardKeys(
    page: PrinterPage, card: () -> Panel, camera: () -> RoomCamera, alpha: () -> Float, canTouch: Boolean, swipe: Modifier,
    printer: PrinterActions, asksStop: Boolean, onAskStop: (Boolean) -> Unit, onNotice: (String?) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val busy = remember { mutableStateSetOf<String>() }

    /** Shows [doing] until the printer says that it's done. Each key waits by itself, so you can stop while it's pausing. */
    fun send(key: String, doing: String, failed: String, action: suspend () -> Boolean) {
        if (!busy.add(key)) return
        onNotice(doing)
        scope.launch {
            try {
                onNotice(if (action()) null else failed)
            } finally {
                busy.remove(key)
            }
        }
    }

    val keys = if (asksStop) listOf(
        CardKey(KEEP_KEY, Sign.Back, "Don’t stop", UNLIT_LOOK) { onAskStop(false) },
        CardKey(KEYS[2], Sign.Stop, "Stop it", CONFIRM_LOOK, "Stop the print") {
            onAskStop(false)
            send("stop", "Stopping…", "No answer. Check the printer") { printer.control(PrintCommand.Stop) }
        },
    ) else listOf(
        CardKey(KEYS[0], if (page.isPaused) Sign.Play else Sign.Pause, if (page.isPaused) "Resume" else "Pause", PAUSE_LOOK.unless(page.isPrinting)) {
            when {
                !page.isPrinting -> onNotice(if (page.canStop) "The print hasn’t started yet" else "Nothing is printing")
                page.isPaused -> send("pause", "Resuming…", "No answer. Check the printer") { printer.control(PrintCommand.Resume) }
                else -> send("pause", "Pausing…", "No answer. Check the printer") { printer.control(PrintCommand.Pause) }
            }
        },
        CardKey(KEYS[1], Sign.Stop, "Stop", STOP_LOOK.unless(page.canStop)) {
            if (!page.canStop) onNotice("Nothing is printing") else if ("stop" !in busy) onAskStop(true)
        },
        // It only lights up when the printer says that its light is on.
        CardKey(
            KEYS[2], Sign.Light, "Light", if (page.isLightOn == true) LIT_LOOK else UNLIT_LOOK,
            "Light" + when (page.isLightOn) { true -> ", on"; false -> ", off"; null -> "" },
        ) {
            val isOn = page.isLightOn != true
            send("light", if (isOn) "Turning the light on…" else "Turning the light off…", "The light didn’t respond") { printer.switchLight(isOn) }
        },
    )
    val sources = remember(asksStop) { List(3) { MutableInteractionSource() } }
    val depths = sources.map { keyDepth(it) }

    val painter = remember { KeyPainter() }
    Canvas(Modifier.fillMaxSize()) {
        val seen = alpha()
        if (seen <= 0.01f) return@Canvas
        val face = card().face
        val view = camera()
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            painter.start(canvas, view)
            if (seen < 1f) canvas.saveLayerAlpha(0f, 0f, size.width, size.height, (seen * 255).toInt())
            // From the furthest to the nearest, as the nearer ones may cover the others
            for (i in keys.indices.sortedByDescending { i -> view.toView(face.at(keys[i].area.left, 0f)).z }) {
                keys[i].run { painter.key(face, area, depths[i].value, sign, name, look) }
            }
            if (seen < 1f) canvas.restore()
        }
    }
    if (!canTouch) return

    val least = 48 * LocalDensity.current.density // some keys look a little smaller, on an A1
    keys.forEachIndexed { i, key ->
        TouchBox({ camera().cornersOf(card().face, key.area, KEY_THICK) }, swipe, key.label, least, source = sources[i]) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            key.onPress()
        }
    }
}

/** The part of the progress bar that you drag. [matrix] puts the card on the screen. */
@Composable
internal fun LayerSlider(page: PrinterPage, shownLayer: Int?, matrix: () -> FloatArray?, scale: Float, corners: () -> List<Offset>?, least: Float, onLayer: (Int) -> Unit) {
    val setTo by rememberUpdatedState { x: Float ->
        val left = corners()?.minOf { it.x }
        val values = matrix()
        if (left != null && values != null) onLayer(layerAt(values, scale, left + x, page.layers))
    }
    Placed(corners, least) {
        Box(
            Modifier.semantics {
                contentDescription = "Layer to show"
                progressBarRangeInfo = ProgressBarRangeInfo((shownLayer ?: page.layer).toFloat(), 1f..page.layers.coerceAtLeast(2).toFloat())
                setProgress { onLayer(it.roundToInt().coerceIn(1, page.layers.coerceAtLeast(1))); true }
            }.pointerInput(Unit) {
                awaitEachGesture {
                    val finger = awaitFirstDown()
                    finger.consume()
                    setTo(finger.position.x)
                    while (true) {
                        val change = awaitPointerEvent().changes.find { it.id == finger.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        setTo(change.position.x)
                    }
                }
            },
        )
    }
}

@Composable
private fun keyDepth(source: MutableInteractionSource): State<Float> {
    val isPressed by source.collectIsPressedAsState()
    return animateFloatAsState(if (isPressed) PRESSED else 0f, spring(stiffness = 1500f), label = "key")
}

/** A rectangle with round corners on the face, [n] cm out of it. */
private fun Face.rounded(area: Area, radius: Float, n: Float): List<Point3> {
    val middles = listOf(area.right - radius to area.top + radius, area.right - radius to area.bottom - radius, area.left + radius to area.bottom - radius, area.left + radius to area.top + radius)
    return middles.flatMapIndexed { quarter, (u, v) ->
        List(7) { i ->
            val angle = ((quarter - 1) + i / 6f) * PI.toFloat() / 2
            at(u + radius * cos(angle), v + radius * sin(angle), n)
        }
    }
}

private val TEXT = rgb(0xF1F3F4)
private val AMBER = rgb(0xFFB23E)

private enum class Sign { Pause, Play, Stop, Light, Back }

private class KeyLook(val face: Int, val side: Int, val edge: Int, val ink: Int) {
    /** Greyed out when there is nothing to use it for. */
    fun unless(isOn: Boolean) = if (isOn) this else KeyLook(off(face), off(side), off(edge), off(ink))
    private fun off(color: Int) = color.mixedWith(rgb(0x1D2226), 0.6f)
}

private val PAUSE_LOOK = KeyLook(rgb(0xDEE3E7), rgb(0x848F97), rgb(0xFFFFFF), rgb(0x15181B))
private val STOP_LOOK = KeyLook(rgb(0x341D1C), rgb(0x7A302A), rgb(0xFF9688), rgb(0xFFB3A3))
private val CONFIRM_LOOK = KeyLook(rgb(0xB5392D), rgb(0x74231B), rgb(0xFFB3A3), rgb(0xFFFFFF))
private val LIT_LOOK = KeyLook(rgb(0x302818), rgb(0x966824), AMBER, rgb(0xFFCD78))
private val UNLIT_LOOK = KeyLook(rgb(0x1D2328), rgb(0x434D55), rgb(0x8E9BA5), TEXT)

/** Draws shapes that are in the room on the flat screen, from back to front. */
private class KeyPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val path = Path()
    private val matrix = Matrix()
    private lateinit var canvas: android.graphics.Canvas
    private lateinit var view: RoomCamera

    fun start(canvas: android.graphics.Canvas, view: RoomCamera) {
        this.canvas = canvas
        this.view = view
    }

    private fun outlineOf(corners: List<Point3>): Boolean {
        path.rewind()
        corners.forEachIndexed { i, corner ->
            val (x, y) = view.project(corner) ?: return false
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return true
    }

    fun shape(corners: List<Point3>, color: Int) {
        if (!outlineOf(corners)) return
        fill.color = color
        canvas.drawPath(path, fill)
    }

    fun edge(corners: List<Point3>, color: Int, width: Float) {
        if (!outlineOf(corners)) return
        line.color = color
        line.strokeWidth = width * view.scale
        canvas.drawPath(path, line)
    }

    /** Pushes an outline out of the [on] face, from [from] to [from] + [height]. Sides that face up are lighter. */
    fun solid(on: Face, height: Float, face: Int, side: Int, from: Float = 0f, edge: Int? = null, outline: (n: Float) -> List<Point3>) {
        val low = outline(from)
        val high = outline(from + height)
        // Its sides are drawn from the furthest to the nearest, so the nearer ones cover the others.
        val order = low.indices.sortedByDescending { view.toView(low[it]).z }
        for (i in order) {
            val next = (i + 1) % low.size
            val along = low[next] - low[i]
            if ((along dot along) < 1e-6f) continue
            val facing = (along cross on.out).toLength1()
            shape(listOf(low[i], low[next], high[next], high[i]), side.mixedWith(if (facing.z > 0) rgb(0xFFFFFF) else rgb(0), 0.22f * abs(facing.z)))
        }
        shape(high, face)
        if (edge != null) edge(high, edge, 0.7f)
    }

    /** One word around its middle. */
    fun label(on: Face, text: String, u: Float, v: Float, n: Float, size: Float, color: Int) = onFace(on, u, v, n) {
        letters.textSize = size * DOTS
        letters.color = color
        letters.textAlign = Paint.Align.CENTER
        canvas.drawText(text, 0f, -(letters.ascent() + letters.descent()) / 2, letters)
    }

    private fun onFace(on: Face, u: Float, v: Float, n: Float, draw: () -> Unit) {
        matrix.setValues(view.matrixFor(on.at(u, v, n), on.across, on.down, 1 / DOTS) ?: return)
        canvas.save()
        canvas.concat(matrix)
        draw()
        canvas.restore()
    }

    /** A sign of [size] cm, drawn on a grid of 24 by 24 like the other icons. */
    private fun sign(on: Face, sign: Sign, u: Float, v: Float, n: Float, size: Float, color: Int) = onFace(on, u - size / 2, v - size / 2, n) {
        canvas.scale(size * DOTS / 24, size * DOTS / 24)
        fill.color = color
        line.color = color
        line.strokeWidth = 2f
        when (sign) {
            Sign.Pause -> {
                canvas.drawRoundRect(5.5f, 4f, 10f, 20f, 1.2f, 1.2f, fill)
                canvas.drawRoundRect(14f, 4f, 18.5f, 20f, 1.2f, 1.2f, fill)
            }
            Sign.Play -> {
                path.rewind()
                path.moveTo(7f, 4f); path.lineTo(20f, 12f); path.lineTo(7f, 20f); path.close()
                canvas.drawPath(path, fill)
            }
            Sign.Stop -> canvas.drawRoundRect(5f, 5f, 19f, 19f, 2f, 2f, fill)
            Sign.Back -> {
                path.rewind()
                path.moveTo(9f, 5f); path.lineTo(4f, 10f); path.lineTo(9f, 15f)
                path.moveTo(4f, 10f); path.lineTo(15f, 10f); path.cubicTo(21.5f, 10f, 21.5f, 19f, 15f, 19f); path.lineTo(11f, 19f)
                canvas.drawPath(path, line)
            }
            Sign.Light -> {
                path.rewind()
                path.moveTo(9f, 18f); path.lineTo(15f, 18f); path.moveTo(10f, 21f); path.lineTo(14f, 21f)
                path.moveTo(8.5f, 15f); path.cubicTo(3.5f, 11f, 6f, 4f, 12f, 4f); path.cubicTo(18f, 4f, 20.5f, 11f, 15.5f, 15f); path.close()
                canvas.drawPath(path, line)
            }
        }
    }

    /** A thick key like a small card. Pressing it sinks it into the card by [depth], which is below 0. */
    fun key(on: Face, area: Area, depth: Float, sign: Sign, name: String, look: KeyLook) {
        fun outline(n: Float) = on.rounded(area, 1.8f, n)
        val top = KEY_THICK + depth
        if (Build.VERSION.SDK_INT >= 28 && outlineOf(outline(0f))) {
            shadow.color = look.side
            shadow.setShadowLayer(8 * view.scale, 0f, (5 + 2 * depth) * view.scale, 0x99000000.toInt())
            canvas.drawPath(path, shadow)
        }
        solid(on, top, look.face, look.side, edge = look.edge, outline = ::outline)
        shape(on.rounded(Area(area.left + 0.6f, area.right - 0.6f, area.top + 0.6f, area.top + 4.6f), 1.4f, top), rgb(0xFFFFFF, 0.05f))
        val middle = (area.left + area.right) / 2
        sign(on, sign, middle, area.top + 4.5f, top, 4.8f, look.ink)
        label(on, name, middle, area.top + 9.4f, top, 2.9f, look.ink)
    }

    private companion object {
        /** Text is drawn at this many pixels per cm, and then turned to its place. */
        const val DOTS = 40f
    }
}
