package com.dmballesteros.dmbhandy.ui.workshop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.dmballesteros.dmbhandy.data.gcode.PrintMesh
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.ToneMapper
import io.github.sceneview.RenderQuality
import io.github.sceneview.SceneScope
import io.github.sceneview.SceneView
import io.github.sceneview.node.CameraNode
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.rememberView
import kotlin.math.min

/** Everything needed to draw one printer. */
data class PrinterLook(
    val id: Long,
    /** Has no case, such as an A1. */
    val isOpen: Boolean,
    val isOnline: Boolean,
    /** The nozzle is printing right now. */
    val isMoving: Boolean,
    val ams: AmsLook?,
    val print: PrintMesh?,
    val layer: Int,
    /** The filament's colour. */
    val color: Int,
)

// Most prints are small compared to the printer, so we show them larger, as in the design. In mm.
private const val LARGEST_ZOOM = 2.67f
private const val ROOM_ON_BED = 200f
private const val ROOM_IN_CLOSED = 260f
private const val ROOM_IN_OPEN = 180f

private fun zoomFor(print: PrintMesh, isOpen: Boolean) = min(
    LARGEST_ZOOM,
    min(ROOM_ON_BED / maxOf(print.width, print.depth, 1f), (if (isOpen) ROOM_IN_OPEN else ROOM_IN_CLOSED) / print.height.coerceAtLeast(1f)),
)

/** Where the moving parts of a printer are, seen from the printer. [spin] goes from 0 to 1 for each round. */
internal class Motion(private val look: PrinterLook, spin: Float) {
    val zoom = look.print?.let { zoomFor(it, look.isOpen) } ?: 1f
    private val printed = (look.print?.printedHeight(look.layer) ?: 0f) * zoom / 10
    private val along = look.print?.takeIf { look.isMoving }?.nozzleAt(look.layer, spin)?.let { (x, y) -> x * zoom / 10 to y * zoom / 10 }

    val nozzle: Point3
    val bed: Point3

    init {
        if (look.isOpen) {
            nozzle = Point3(along?.first ?: -14f, 5f, OPEN_BED + printed + if (look.isMoving) 0f else 4f)
            bed = Point3(0f, 5 - (along?.second ?: 0f), OPEN_BED)
        } else {
            nozzle = Point3(along?.first ?: -12f, along?.second ?: -10f, CLOSED_NOZZLE)
            bed = Point3(0f, 0f, if (look.isOnline && look.print != null) CLOSED_NOZZLE - printed - (if (look.isMoving) 0f else 3f) else 12f)
        }
    }
}

/** The room in 3D. It only draws, and doesn't react to touch. */
@Composable
internal fun WorkshopScene(
    printers: List<PrinterLook>,
    levels: Int,
    freeSpots: List<Spot>,
    /** The spot of a printer that may be removed, which has the same dashed box. */
    emptySpot: Point3?,
    spotOf: (Long) -> Point3,
    /** The printer to look at, and how far the camera has moved to it, from 0 to 1. */
    focusId: Long?,
    zoom: () -> Float,
    /** How clearly to show the edges of the printer in focus and its AMS, from 0 to 1. */
    outline: () -> Float,
    camera: () -> RoomCamera,
    spin: () -> Float,
    modifier: Modifier = Modifier,
    onFrame: ((Long) -> Unit)? = null,
) {
    val engine = rememberEngine()
    val materialLoader = rememberMaterialLoader(engine)
    val cameraNode = rememberCameraNode(engine)
    val view = rememberView(engine)
    // Show colours exactly as they are, instead of like a photo
    DisposableEffect(view) {
        val grading = ColorGrading.Builder().toneMapper(ToneMapper.Linear()).build(engine)
        view.colorGrading = grading
        onDispose { engine.destroyColorGrading(grading) }
    }
    val cameras = following(camera)
    LaunchedEffect(cameraNode) { cameras.collect(cameraNode::follow) }
    SceneView(
        modifier = modifier,
        engine = engine,
        view = view,
        materialLoader = materialLoader,
        mainLightNode = null,
        fillLightNode = null,
        cameraNode = cameraNode,
        cameraManipulator = null,
        autoCenterContent = false,
        renderQuality = RenderQuality.Performance,
        onFrame = { time ->
            // The engine goes back to its own lens when the size of the picture changes.
            cameraNode.follow(camera())
            onFrame?.invoke(time)
        },
    ) {
        val roomDim = { 0.62f * ease(zoom()) }
        val still = { Place(Point3(0f, 0f, 0f)) }
        Painted(remember(levels) { roomShapes(levels) }, roomDim, still)
        LampLight(roomDim)
        val free = remember { freeSpotShapes() }
        for (spot in freeSpots) key(spot.at) {
            Painted(free, if (focusId == NEW_PRINTER) { { 0f } } else roomDim) { Place(spot.at) }
        }
        if (emptySpot != null) Painted(remember { freeSpotShapes(hasPlus = false) }, { 0f }) { Place(emptySpot) }
        for (printer in printers) key(printer.id) {
            val isFocus = printer.id == focusId
            Printer(printer, hasGuides = isFocus, dim = if (isFocus) { { 0f } } else roomDim, spot = { spotOf(printer.id) }, spin)
            if (isFocus) PrinterOutline(printer, outline, spot = { spotOf(printer.id) }, spin)
        }
    }
}

private fun CameraNode.follow(camera: RoomCamera) {
    position = camera.position.inEngine()
    lookAt((camera.position + camera.forward * 100f).inEngine())
    val near = 0.5
    fun side(pixels: Float) = pixels * near / camera.focal
    setProjection(
        Camera.Projection.PERSPECTIVE, -side(camera.cx), side(camera.width - camera.cx),
        -side(camera.height - camera.cy), side(camera.cy), near, 400.0,
    )
}

/** The edges of the printer in one colour, and those of its AMS in another. They match the lines to the panels. */
@Composable
private fun SceneScope.PrinterOutline(look: PrinterLook, strength: () -> Float, spot: () -> Point3, spin: () -> Float) {
    Outline(remember(look.isOpen) { outline(printerEdges(look.isOpen), PRINTER_OUTLINE) }, strength) { Place(spot()) }
    if (look.isOpen) Outline(remember { outline(openBedEdges(), PRINTER_OUTLINE) }, strength) {
        Place(spot() + Motion(look, if (look.isMoving) spin() else 0f).bed)
    }
    val isLite = look.ams?.isLite ?: return
    Outline(remember(isLite) { outline(amsEdges(isLite), AMS_OUTLINE) }, strength) { Place(spot()) }
}

@Composable
private fun SceneScope.Printer(look: PrinterLook, hasGuides: Boolean, dim: () -> Float, spot: () -> Point3, spin: () -> Float) {
    val isLit = look.isOnline
    val open = look.isOpen
    fun motion() = Motion(look, if (look.isMoving) spin() else 0f)
    val body = remember(open, isLit) { if (open) openPrinterShapes(isLit, isLit) else closedPrinterShapes(isLit, isLit) }
    val bed = remember(open, isLit) { if (open) openBedShapes(isLit) else closedBedShapes(isLit) }
    val bar = remember(open, isLit) { if (open) openBarShapes(isLit) else closedBarShapes() }
    val tool = remember(open, isLit) { if (open) openToolShapes(isLit) else closedToolShapes(isLit) }
    Painted(bed, dim) { Place(spot() + motion().bed) }
    Painted(bar, dim) {
        val nozzle = motion().nozzle
        Place(spot() + if (open) Point3(0f, 0f, nozzle.z) else Point3(0f, nozzle.y, nozzle.z))
    }
    Painted(tool, dim) { Place(spot() + motion().nozzle) }
    Painted(body, dim) { Place(spot()) }
    if (look.print != null && isLit) {
        Print(look.print, look.layer, look.color, isLit, hasGuides, motion().zoom, dim) { Place(spot() + motion().bed) }
    }

    val ams = look.ams ?: return
    Painted(remember(ams) { if (ams.isLite) amsLiteShapes(ams) else amsBoxShapes(ams) }, dim) { Place(spot()) }
    spoolPlaces(ams.isLite).take(ams.slots.size).forEachIndexed { i, at ->
        val turns = i == ams.active && look.isMoving
        key(i, turns) { Painted(remember { spokeShapes() }, dim) { Place(spot() + at, if (turns) spin() * 360 else 36f) } }
    }
    if (ams.isLite) {
        // Rebuilding the tubes for every picture would be slow, so they follow the tool head in small steps.
        val step = motion().nozzle.let { (it.x / 1.5f).toInt() }
        val head = Point3(step * 1.5f, 4f, motion().nozzle.z + 11)
        Painted(remember(ams, head) { tubeShapes(ams, head) }, dim) { Place(spot()) }
    }
}
