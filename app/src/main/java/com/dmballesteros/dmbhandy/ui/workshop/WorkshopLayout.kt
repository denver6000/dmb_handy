package com.dmballesteros.dmbhandy.ui.workshop

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Everything in the room is in cm: x to the right, y towards the viewer and z up. The numbers come from the
// approved design, which was drawn for a screen of 390 by 844.
internal const val DESIGN_WIDTH = 390f
internal const val DESIGN_HEIGHT = 844f

/** A panel is 350 pixels wide in the design, and 44 cm in the room. */
internal const val PANEL_WIDTH = 350f
internal const val PANEL_CM = 44f / PANEL_WIDTH

/** An AMS lite stands this far to the right of its printer. */
internal const val LITE_X = 34f
private const val PRINTER_WIDTH = 39f
private const val WITH_LITE_WIDTH = 66f

data class Point3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Point3) = Point3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Point3) = Point3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = Point3(x * k, y * k, z * k)
    infix fun dot(o: Point3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Point3) = Point3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun toLength1() = this * (1 / sqrt(this dot this))
}

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun mix(a: Point3, b: Point3, t: Float) = a + (b - a) * t

/** Starts and ends gently. */
internal fun ease(t: Float) = t * t * (3 - 2 * t)

/** A place for a printer. [middle] is the middle of everything that stands there, including an AMS lite. */
data class Spot(val at: Point3, val middle: Float)

/** Two spots on each level: the bench, then the shelves. There are always at least four. */
internal fun levelsFor(places: Collection<Int>) = max(2, (places.maxOrNull() ?: 0) / 2 + 1)

/** Each level shares its width between its two spots, as an AMS lite needs room beside the printer. */
internal fun spotsFor(levels: Int, spotsWithLite: Set<Int>): List<Spot> = List(levels * 2) { i ->
    fun width(spot: Int) = if (spot in spotsWithLite) WITH_LITE_WIDTH else PRINTER_WIDTH
    val left = i - i % 2
    val gap = (126 - width(left) - width(left + 1)) / 3
    val start = if (i % 2 == 0) -63 + gap else 63 - gap - width(i)
    Spot(Point3(start + 19.5f, if (left == 0) 30f else 26f, 75f * (i / 2 + 1)), start + width(i) / 2)
}

/** Which spot each printer has. Keeps the [saved] ones, and gives the others the first free spot. */
internal fun placesFor(printers: List<Long>, saved: Map<Long, Int>): Map<Long, Int> {
    val places = mutableMapOf<Long, Int>()
    for (id in printers) saved[id]?.takeIf { it >= 0 && it !in places.values }?.let { places[id] = it }
    for (id in printers) if (id !in places) places[id] = generateSequence(0) { it + 1 }.first { it !in places.values }
    return places
}

internal fun isBack(angle: Float) = cos(angle) < 0

/** A sheet of data that floats in the room. [across] is the direction of its lines of text. */
data class Panel(val topLeft: Point3, val across: Point3, val height: Float) {
    val facing = Point3(-across.y, across.x, 0f)
    val center = topLeft + across * (PANEL_WIDTH / 2 * PANEL_CM) - Point3(0f, 0f, height / 2 * PANEL_CM)

    /** Turned around its upright middle line. From a quarter turn on you see the other side, which has its own text. */
    fun turned(angle: Float): Panel {
        val side = if (isBack(angle)) -1f else 1f
        val across = (across * cos(angle) + facing * sin(angle)) * side
        return Panel(center - across * (PANEL_WIDTH / 2 * PANEL_CM) + Point3(0f, 0f, height / 2 * PANEL_CM), across, height)
    }
}

/** Where to stand: [x] and [z] from the printer to what we look at, from [distance], with that at height [cy]. */
internal data class NearView(val x: Float, val z: Float, val distance: Float, val cy: Float)

/** A line from the edge of a printer or AMS to its panel. */
internal data class Link(val from: Point3, val to: Point3, val color: Int)

/** Everything about looking at one printer from close by. */
internal class Focus(
    val spot: Point3,
    /** 1 when the panels are to the right of the printer, -1 when they are to the left. */
    val side: Float,
    val view: NearView,
    /** For the small picture, which has no panels. */
    val smallView: NearView,
    val print: Panel,
    val ams: Panel?,
    /** Lines to the panels, from the lit edges of what each one is about. */
    val links: List<Link>,
    /** Has an AMS lite beside it, and its panels above it. */
    val isLite: Boolean = false,
)

internal const val PRINT_PANEL_HEIGHT = 444f
internal const val AMS_PANEL_HEIGHT = 270f
internal const val LITE_PANEL_HEIGHT = 200f

internal fun focusOn(spot: Point3, hasAms: Boolean, isLite: Boolean): Focus {
    // One edge of a panel is fixed near the printer, and the other swings a little towards you.
    fun panel(x: Float, y: Float, bottom: Float, height: Float, isLeft: Boolean, angle: Float): Panel {
        val across = Point3(cos(angle), if (isLeft) -sin(angle) else sin(angle), 0f)
        val edge = Point3(x, y, bottom + height * PANEL_CM)
        return Panel(if (isLeft) edge - across * 44f else edge, across, height)
    }
    val (x, y, z) = spot
    val side = if (x < 0) 1f else -1f
    if (hasAms && isLite) {
        // An AMS lite takes up the space beside its printer, so there the panels float above them instead.
        return Focus(
            spot, side, NearView(15f, 50f, 212f, 362f), NearView(15f, 24f, 185f, 284f),
            print = panel(x + 14.4f, y + 21, z + 53, PRINT_PANEL_HEIGHT, true, 0.1f),
            ams = panel(x + 15.6f, y + 21, z + 53, LITE_PANEL_HEIGHT, false, 0.1f),
            links = listOf(
                Link(Point3(x - 4, y - 3, z + 43.5f), Point3(x - 4, y + 20, z + 53), PRINTER_OUTLINE),
                Link(Point3(x + LITE_X - 5.4f, y + 7, z + 33), Point3(x + LITE_X - 5.4f, y + 21, z + 53), AMS_OUTLINE),
            ),
            isLite = true,
        )
    }
    val edge = x + side * 23
    val front = y + 20
    return Focus(
        spot, side,
        view = NearView(side * 23, if (hasAms) 40f else 24f, 184f, if (hasAms) 335f else 320f),
        smallView = if (hasAms) NearView(0f, 34f, 172f, 258f) else NearView(0f, 23f, 135f, 268f),
        // Its keys hang in front of the edge of the bench.
        print = panel(edge, front, z + 45 - PRINT_PANEL_HEIGHT * PANEL_CM, PRINT_PANEL_HEIGHT, side < 0, 0.22f),
        ams = if (hasAms) panel(edge, front, z + 47.5f, AMS_PANEL_HEIGHT, side < 0, 0.22f) else null,
        links = listOfNotNull(
            Link(Point3(x + side * 19.5f, y + 19.5f, z + 24), Point3(edge, front, z + 24), PRINTER_OUTLINE),
            Link(Point3(x + side * 18.4f, y + 14, z + AMS_BOTTOM + 9), Point3(edge, front, z + AMS_BOTTOM + 9), AMS_OUTLINE).takeIf { hasAms },
        ),
    )
}

/**
 * Looks at a printer that is being added, in the part of the screen that its panel leaves free: from [top] to
 * [bottom], in pixels. When the keyboard pushes the panel up, the camera steps back so the printer still fits.
 * [tall] is how high the printer is, with its AMS, and [middle] how far its middle is to the right of its spot.
 */
internal fun focusOnNew(spot: Point3, top: Float, bottom: Float, width: Float, height: Float, tall: Float = 46f, middle: Float = 0f): Focus {
    val scale = min(width / DESIGN_WIDTH, height / DESIGN_HEIGHT)
    val room = ((bottom - top) / scale).coerceAtLeast(60f)
    // 14 cm is some space around it. 700 is how strongly the camera enlarges up close.
    val view = NearView(middle, tall / 2, max(190f + middle * 2, 700 * (tall + 14) / room), (top + bottom) / 2 / height * DESIGN_HEIGHT)
    val plain = focusOn(spot, hasAms = false, isLite = false)
    return Focus(spot, plain.side, view, view, plain.print, null, emptyList())
}

/** A panel's middle and the direction it faces, or something in between while going from one to the other. */
internal data class Aim(val center: Point3, val facing: Point3)

internal val Panel.aim get() = Aim(center, facing)
internal fun mix(a: Aim, b: Aim, t: Float) = Aim(mix(a.center, b.center, t), mix(a.facing, b.facing, t))

/**
 * The camera, with its position and three directions. Something 1 cm wide and 1 cm away is [focal] pixels wide on
 * the screen, and what is straight ahead is at [cx], [cy].
 */
internal data class RoomCamera(
    val position: Point3, val forward: Point3, val right: Point3, val up: Point3,
    val focal: Float, val cx: Float, val cy: Float,
    /** The size of the picture. */
    val width: Float, val height: Float,
    /** Pixels on the screen for one pixel in the design. */
    val scale: Float,
) {
    /** How far to the right, up and ahead a point is, seen from the camera. */
    fun toView(point: Point3): Point3 = (point - position).let { Point3(it dot right, it dot up, it dot forward) }

    /** Where a point is on the screen, or null when it's behind the camera. Twice as far away is half as big. */
    fun project(point: Point3): Pair<Float, Float>? {
        val (x, y, ahead) = toView(point)
        if (ahead < 5f) return null
        return cx + x * focal / ahead to cy - y * focal / ahead
    }

    /**
     * Turns a flat drawing into the [panel] in the room. This is [project] written as one 3 by 3 matrix, row by row,
     * for a drawing where the panel is [PANEL_WIDTH] times [scale] pixels wide.
     */
    fun matrixFor(panel: Panel): FloatArray? = matrixFor(panel.topLeft, panel.across, Point3(0f, 0f, -1f), PANEL_CM / scale)

    /** The same for any flat surface, where one pixel of the drawing is [step] cm in the room. */
    fun matrixFor(topLeft: Point3, acrossIt: Point3, downIt: Point3, step: Float): FloatArray? {
        val corner = toView(topLeft)
        if (corner.z < 5f) return null
        val across = Point3(acrossIt dot right, acrossIt dot up, acrossIt dot forward) * step
        val down = Point3(downIt dot right, downIt dot up, downIt dot forward) * step
        fun x(v: Point3) = (cx * v.z + focal * v.x) / corner.z
        fun y(v: Point3) = (cy * v.z - focal * v.y) / corner.z
        return floatArrayOf(
            x(across), x(down), x(corner),
            y(across), y(down), y(corner),
            across.z / corner.z, down.z / corner.z, 1f,
        )
    }

    /** Where a finger is, on an upright plane through the middle of the printers. */
    fun underFinger(x: Float, y: Float): Point3 {
        val direction = forward + right * ((x - cx) / focal) + up * ((cy - y) / focal)
        return position + direction * ((30 - position.y) / direction.y)
    }
}

/** How the user looks at the room. All angles are in radians. */
internal data class Look(
    val turn: Float,
    val yaw: Float,
    val pitch: Float,
    /** From 0, the whole room, to 1, close to the printer in focus. */
    val zoom: Float,
    /** From 0 to 1, straight in front of a panel. */
    val close: Float,
)

internal fun roomCamera(width: Float, height: Float, levels: Int, look: Look, focus: Focus?, panel: Aim?, panelMiddle: Float = 395f): RoomCamera {
    val scale = min(width / DESIGN_WIDTH, height / DESIGN_HEIGHT)
    val tall = height / scale / DESIGN_HEIGHT // more than 1 on a phone that is taller than in the design
    val more = (levels - 2).coerceAtLeast(0)
    val away = 330f * (1 + 0.33f * more)
    var position = Point3(sin(look.turn) * away, 25 + cos(look.turn) * away, 176f + 37.5f * more)
    var aim = Point3(0f, 25f, 112f + 37.5f * more)
    val zoom = if (focus == null) 0f else ease(look.zoom)
    var cy = 452f
    if (focus != null && zoom > 0) {
        val center = focus.spot + Point3(focus.view.x, 0f, focus.view.z)
        // From the side, the panels come closer. Going back a little keeps them on the screen.
        val distance = focus.view.distance * (1 + 0.55f * max(0f, abs(look.yaw) - 0.16f))
        val flat = cos(look.pitch) * distance
        val near = center + Point3(sin(look.yaw) * flat, cos(look.yaw) * flat, sin(look.pitch) * distance)
        position = mix(position, near, zoom)
        aim = mix(aim, center, zoom)
        cy = mix(cy, focus.view.cy, zoom)
    }
    if (panel != null && look.close > 0) {
        // On to a panel, until one of its pixels is one in the design
        val t = ease(look.close)
        position = mix(position, panel.center + panel.facing * (700 * PANEL_CM), t)
        aim = mix(aim, panel.center, t)
        cy = mix(cy, panelMiddle, t)
    }
    return cameraAt(position, aim, mix(960f, 700f, zoom) * scale, width / 2, cy * tall * scale, width, height, scale)
}

/** Partly at one camera and partly at another. Both must have the same picture size. */
internal fun mix(a: RoomCamera, b: RoomCamera, t: Float): RoomCamera {
    val position = mix(a.position, b.position, t)
    return cameraAt(position, position + mix(a.forward, b.forward, t), mix(a.focal, b.focal, t), a.cx, mix(a.cy, b.cy, t), a.width, a.height, a.scale)
}

/** The printer in focus on its own, for the small picture. */
internal fun smallCamera(width: Float, height: Float, look: Look, focus: Focus): RoomCamera {
    val center = focus.spot + Point3(focus.smallView.x, 0f, focus.smallView.z)
    val flat = cos(look.pitch) * focus.smallView.distance
    val from = center + Point3(sin(look.yaw) * flat, cos(look.yaw) * flat, sin(look.pitch) * focus.smallView.distance)
    val scale = width / DESIGN_WIDTH
    return cameraAt(from, center, 504 * scale, width / 2, height / 2, width, height, scale)
}

private fun cameraAt(position: Point3, aim: Point3, focal: Float, cx: Float, cy: Float, width: Float, height: Float, scale: Float): RoomCamera {
    val forward = (aim - position).toLength1()
    val right = (Point3(0f, 0f, 1f) cross forward).toLength1()
    return RoomCamera(position, forward, right, forward cross right, focal, cx, cy, width, height, scale)
}

/** Whether a tap is on a printer: inside the box on the screen that holds the printer and its AMS. */
internal fun RoomCamera.isOn(x: Float, y: Float, spot: Point3, hasAms: Boolean, isLite: Boolean): Boolean {
    val corners = listOf(-19.5f, if (hasAms && isLite) 46f else 19.5f).flatMap { dx ->
        listOf(-19.5f, 19.5f).flatMap { dy ->
            listOf(0f, if (hasAms && !isLite) 68f else 46f).map { dz -> project(spot + Point3(dx, dy, dz)) ?: return false }
        }
    }
    return x in corners.minOf { it.first }..corners.maxOf { it.first } && y in corners.minOf { it.second }..corners.maxOf { it.second }
}

/** The spot nearest to where a printer was let go. */
internal fun nearestSpot(spots: List<Spot>, at: Point3): Int =
    spots.indices.minBy { hypot(spots[it].at.x - at.x, spots[it].at.z - at.z) }
