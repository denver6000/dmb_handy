package com.dmballesteros.dmbhandy.ui.workshop

import android.animation.ValueAnimator
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmballesteros.dmbhandy.R
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.ui.edit.EditPrinterUiState
import com.dmballesteros.dmbhandy.ui.edit.EditPrinterViewModel
import com.dmballesteros.dmbhandy.ui.home.HomeViewModel
import com.dmballesteros.dmbhandy.ui.printer.CameraState
import com.dmballesteros.dmbhandy.ui.printer.LogLine
import com.dmballesteros.dmbhandy.ui.printer.PrintViewState
import com.dmballesteros.dmbhandy.ui.printer.PrinterViewModel
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the buttons for one printer do. */
class PrinterActions(val retry: () -> Unit = {}, val retryCamera: () -> Unit = {}, val retryPrint: () -> Unit = {}, val forget: () -> Unit = {})

/** The home page: every printer in one 3D room, each with its own live connection. */
@Composable
fun WorkshopScreen(
    viewModel: HomeViewModel = hiltViewModel(), newPrinter: EditPrinterViewModel = hiltViewModel(key = "new printer"),
    editor: EditPrinterViewModel = hiltViewModel(key = "saved printer"),
) {
    val editForm by editor.state.collectAsStateWithLifecycle()
    val form by newPrinter.state.collectAsStateWithLifecycle()
    val addActions = remember(newPrinter) { AddActions(newPrinter::reset, newPrinter::onFieldChange, newPrinter::next, newPrinter::back) }
    val profiles by viewModel.printers.collectAsStateWithLifecycle()
    val saved by viewModel.places.collectAsStateWithLifecycle()
    var watched by rememberSaveable { mutableStateOf<Long?>(null) } // only one camera at a time, as pictures use a lot of data
    val actions = remember { mutableMapOf<Long, PrinterActions>() }
    val pages = profiles?.map { profile ->
        key(profile.id) {
            val printer = hiltViewModel<PrinterViewModel, PrinterViewModel.Factory>(key = "printer ${profile.id}") { it.create(profile.id) }
            val state by printer.state.collectAsStateWithLifecycle()
            val print by printer.print.collectAsStateWithLifecycle()
            val camera = if (watched == profile.id) printer.camera.collectAsStateWithLifecycle().value else CameraState.Off
            actions[profile.id] = PrinterActions(printer::retry, printer::retryCamera, printer::retryPrint, printer::forget)
            PrinterPage(profile.id, profile.name, PrinterModel.fromSerial(profile.serial), state, print, camera, profile.host, profile.serial)
        }
    }
    val editActions = remember(editor, viewModel) {
        EditActions(editor::edit, editor::onFieldChange, editor::save, editor::reset) { id -> viewModel.remove(id) { actions[id]?.forget() } }
    }
    val changed = editForm.takeIf { it.isDone && it.needsReconnect }?.editingId
    LaunchedEffect(changed) {
        if (changed != null) actions[changed]?.retry()
    }
    LightSystemIcons()
    // The room is dark, whatever the phone's own setting is.
    DMBHandyTheme(darkTheme = true) {
        Workshop(pages, saved, viewModel::savePlaces, form, addActions, onWatch = { watched = it }, actionsFor = { actions[it] ?: PrinterActions() }, editForm = editForm, editActions = editActions)
    }
}

private enum class PanelName { Print, Ams }

@Composable
internal fun Workshop(
    pages: List<PrinterPage>?,
    savedPlaces: Map<Long, Int>,
    onSavePlaces: (Map<Long, Int>) -> Unit,
    /** The printer that is being added, if any. */
    form: EditPrinterUiState = EditPrinterUiState(),
    addActions: AddActions = AddActions(),
    onWatch: (Long?) -> Unit = {},
    actionsFor: (Long) -> PrinterActions = { PrinterActions() },
    /** The detail of a saved printer that is being changed, if any. */
    editForm: EditPrinterUiState = EditPrinterUiState(),
    editActions: EditActions = EditActions(),
    /** For tests: the printer to start with. */
    startAt: Long? = null,
    onFrame: ((Long) -> Unit)? = null,
) {
    val printers = pages.orEmpty()
    val density = LocalDensity.current.density
    val focusManager = LocalFocusManager.current
    var size by remember { mutableStateOf(IntSize.Zero) }

    var near by rememberSaveable { mutableStateOf(startAt) }
    // Kept while zooming out again
    var focusId by rememberSaveable { mutableStateOf(startAt) }
    var panel by rememberSaveable { mutableStateOf<PanelName?>(null) }
    var isVideoLarge by rememberSaveable { mutableStateOf(false) }
    var shownLayer by rememberSaveable { mutableStateOf<Int?>(null) }
    var isArranging by rememberSaveable { mutableStateOf(false) }
    var isLogOpen by rememberSaveable { mutableStateOf(false) }
    var isRemoving by rememberSaveable { mutableStateOf(false) }
    // The print card shows its back, with the saved details. [flip] counts half turns, so the back is any odd number.
    var isTurned by rememberSaveable { mutableStateOf(false) }
    val flip = remember { Animatable(if (isTurned) 1f else 0f) }
    val scope = rememberCoroutineScope()
    fun turnCard(to: Int = flip.targetValue.roundToInt() - 1) {
        isTurned = to % 2 != 0
        scope.launch { flip.animateTo(to.toFloat(), tween(450)) }
    }
    fun showSide(isBack: Boolean) {
        if (isTurned != isBack) turnCard()
    }

    // Adding a printer: its spot, and which printers were there before, to recognise the new one.
    var newSpot by rememberSaveable { mutableIntStateOf(0) }
    var idsBefore by rememberSaveable { mutableStateOf<LongArray?>(null) }
    val addedId = idsBefore?.let { before -> printers.firstOrNull { it.id !in before }?.id }
    val newModel = PrinterModel.fromSerial(form.serial)
    val panelTop = remember { mutableFloatStateOf(0f) }
    val drop = remember { Animatable(1f) }
    LaunchedEffect(newModel != null) {
        drop.snapTo(1f)
        if (newModel != null) drop.animateTo(0f, tween(500))
    }

    val zoom = remember { Animatable(if (near == null) 0f else 1f) }
    val close = remember { Animatable(if (panel == null) 0f else 1f) }
    val towardsAms = remember { Animatable(if (panel == PanelName.Ams) 1f else 0f) }
    var turn by rememberSaveable { mutableFloatStateOf(0.12f) }
    val places = remember(printers.map { it.id }, savedPlaces, addedId, newSpot) {
        val known = if (addedId != null && addedId !in savedPlaces) savedPlaces + (addedId to newSpot) else savedPlaces
        placesFor(printers.map { it.id }, known)
    }
    LaunchedEffect(addedId) {
        if (addedId == null) return@LaunchedEffect
        onSavePlaces(places)
        addActions.reset()
    }
    // Look from the side of the room that the printer isn't on. The even spots are on the left.
    var yaw by rememberSaveable { mutableFloatStateOf(if ((places[startAt] ?: 0) % 2 == 0) 0.16f else -0.16f) }
    var pitch by rememberSaveable { mutableFloatStateOf(0.07f) }

    // One more than there are printers, so there's always a free spot to add one.
    val levels = maxOf(levelsFor(places.values), (printers.size + 2) / 2)
    val withLite = printers.filter { it.isOnline && it.isLite }.mapNotNull { places[it.id] }.toSet()
    val spots = remember(levels, withLite) { spotsFor(levels, withLite) }
    var held by remember { mutableStateOf<Pair<Long, Point3>?>(null) }
    val nowSpots by rememberUpdatedState(spots)
    val nowPlaces by rememberUpdatedState(places)
    val nowPrinters by rememberUpdatedState(printers)
    fun spotOf(id: Long): Point3 = if (id == NEW_PRINTER) nowSpots[newSpot].at + Point3(0f, 0f, 25 * drop.value) else held?.takeIf { it.first == id }?.second ?: nowSpots[nowPlaces[id] ?: 0].at

    val page = printers.find { it.id == focusId }
    val focus = remember(focusId, places, spots, page?.hasAms, page?.isLite, page?.isOnline) {
        page?.let { focusOn(spots[places.getValue(it.id)].at, it.isOnline && it.hasAms, it.isLite) }
    }
    val nowFocus by rememberUpdatedState(focus)
    // Where we are leaving from when the printer has just been removed
    var lastFocus by remember { mutableStateOf<Focus?>(null) }
    SideEffect { if (focus != null) lastFocus = focus }

    // Without panels around it, the printer goes to the middle, above a panel at the bottom of the screen.
    val isAlone = page != null && panel == null && (isRemoving || !page.isOnline)
    val alone = remember { Animatable(if (isAlone) 1f else 0f) }
    val askTop = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(near, isAlone) {
        if (near == null || near == NEW_PRINTER) return@LaunchedEffect // stays as it is while zooming out
        val goal = if (isAlone) 1f else 0f
        if (zoom.value < 0.05f) return@LaunchedEffect alone.snapTo(goal)
        // A connection that drops is often back very soon.
        if (isAlone && !isRemoving && zoom.value == 1f && close.value == 0f) delay(1500)
        alone.animateTo(goal, tween(600, easing = LinearEasing))
    }
    val ime = WindowInsets.ime
    val nowDensity = LocalDensity.current

    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    fun camera(): RoomCamera {
        val width = size.width.coerceAtLeast(1).toFloat()
        val height = size.height.coerceAtLeast(1).toFloat()
        val headerBottom = statusBar + 64 * density
        val target = if (focusId == NEW_PRINTER) {
            focusOnNew(nowSpots[newSpot].at, headerBottom, panelTop.floatValue.takeIf { it > 0 } ?: (height * 0.5f), width, height)
        } else {
            nowFocus ?: lastFocus
        }
        val aim = target?.let { f -> f.ams?.let { mix(f.print.aim, it.aim, ease(towardsAms.value)) } ?: f.print.aim }
        // A card with a box to type in stays between the header and the keyboard.
        val scale = min(width / DESIGN_WIDTH, height / DESIGN_HEIGHT)
        val usual = 395f / DESIGN_HEIGHT * height
        val half = PRINT_PANEL_HEIGHT / 2 * scale
        val keyboard = ime.getBottom(nowDensity)
        val middle = if (keyboard > 0 && isTurned) min(usual, max((headerBottom + height - keyboard) / 2, headerBottom + half)) else usual
        val view = roomCamera(width, height, levels, Look(turn, yaw, pitch, zoom.value, close.value), target, aim, middle / height * DESIGN_HEIGHT)
        if (alone.value == 0f || target == null || focusId == NEW_PRINTER) return view
        val hasAms = target.ams != null
        val isLite = nowPrinters.find { it.id == focusId }?.isLite == true
        val single = focusOnNew(
            target.spot, headerBottom, askTop.floatValue.takeIf { it > 0 } ?: (height * 0.55f), width, height,
            tall = if (hasAms && !isLite) 69f else 46f, middle = if (hasAms && isLite) 13f else 0f,
        )
        return mix(view, roomCamera(width, height, levels, Look(turn, yaw, pitch, zoom.value, 0f), single, null), ease(alone.value))
    }

    // Time for everything that moves by itself, in seconds. Stands still when the phone's animations are off.
    val time = remember { mutableFloatStateOf(0f) }
    val spin = remember { mutableFloatStateOf(0.2f) }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos {
            val passed = ((it - last) / 1e9f).coerceAtMost(0.05f)
            last = it
            time.floatValue += passed
            spin.floatValue = (spin.floatValue + passed * 0.2f) % 1
        }
    }

    LaunchedEffect(near) { onWatch(near.takeIf { it != NEW_PRINTER }) }
    LaunchedEffect(near) { zoom.animateTo(if (near == null) 0f else 1f, tween(if (near == null) 600 else 800, easing = LinearEasing)) }
    LaunchedEffect(panel) {
        val goal = if (panel == PanelName.Ams) 1f else 0f
        if (panel != null && close.value < 0.05f) towardsAms.snapTo(goal)
        else if (panel != null) launch { towardsAms.animateTo(goal, tween(500, easing = LinearEasing)) }
        close.animateTo(if (panel == null) 0f else 1f, tween(if (panel == null) 550 else 700, easing = LinearEasing))
    }

    fun enter(id: Long) {
        focusId = id
        val isLeft = spotOf(id).x < 0
        yaw = if (isLeft) 0.16f else -0.16f
        pitch = 0.07f
        panel = null
        isVideoLarge = false
        shownLayer = null
        isRemoving = false
        editActions.cancel()
        showSide(isBack = false)
        near = id
    }
    fun leave() {
        when {
            isLogOpen -> isLogOpen = false
            near == NEW_PRINTER -> {
                focusManager.clearFocus() // or the keyboard opens again for the earlier question
                if (!addActions.back()) {
                    near = null
                    addActions.reset()
                }
            }
            editForm.editingId != null -> {
                focusManager.clearFocus()
                editActions.cancel()
            }
            isRemoving -> isRemoving = false
            panel != null -> panel = null
            isVideoLarge -> isVideoLarge = false
            else -> { near = null; shownLayer = null }
        }
    }
    fun startAdding(spot: Int) {
        addActions.reset()
        newSpot = spot
        idsBefore = printers.map { it.id }.toLongArray()
        panelTop.floatValue = 0f
        enter(NEW_PRINTER)
        yaw = if (nowSpots[spot].at.x < 0) 0.3f else -0.3f
    }
    // Saved, so step back and watch it connect.
    LaunchedEffect(form.isDone) { if (form.isDone && near == NEW_PRINTER) near = null }
    // Changed. With a new address or code the printer connects again, so step back to watch that.
    LaunchedEffect(editForm.isDone) {
        if (!editForm.isDone) return@LaunchedEffect
        focusManager.clearFocus()
        if (editForm.needsReconnect) {
            panel = null
            showSide(isBack = false)
        }
        editActions.cancel()
    }
    LaunchedEffect(panel) { if (panel == null) editActions.cancel() }
    fun moveTo(id: Long, spot: Int) {
        val new = nowPlaces.toMutableMap()
        val other = new.entries.find { it.value == spot && it.key != id }?.key
        if (other != null) new[other] = new.getValue(id)
        new[id] = spot
        onSavePlaces(new)
    }
    BackHandler(near != null || isLogOpen) { leave() }
    // The printer may have been deleted.
    LaunchedEffect(printers, near) { if (pages != null && near != null && near != NEW_PRINTER && printers.none { it.id == near }) near = null }

    fun printerAt(point: Offset): Long? = camera().let { view ->
        nowPrinters.find { view.isOn(point.x, point.y, spotOf(it.id), it.isOnline && it.hasAms, it.isLite) }?.id
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF2A3137)).onSizeChanged { size = it }) {
        val takenSpots = places.values.toSet()
        // Dark, as it isn't connected yet
        val newLook = newModel?.takeIf { focusId == NEW_PRINTER && addedId == null }?.let {
            PrinterLook(NEW_PRINTER, it == PrinterModel.A1 || it == PrinterModel.A1Mini, false, false, null, null, 0, 0)
        }
        val looks = printers.map { it.look(if (it.id == focusId) shownLayer else null) } + listOfNotNull(newLook)
        val isSmall = isVideoLarge && near != null
        if (isSmall) Box(Modifier.fillMaxSize().background(Color(0xFF07090A)))
        val smallWidth = 120 * density
        val smallHeight = 68 * density
        WorkshopScene(
            looks, levels,
            freeSpots = when (near) {
                null -> spots.filterIndexed { i, _ -> i !in takenSpots && (newLook == null || i != newSpot) }
                NEW_PRINTER -> listOfNotNull(spots[newSpot].takeIf { newLook == null && addedId == null })
                else -> emptyList()
            },
            emptySpot = page?.takeIf { isRemoving && near != null }?.let { spots[places.getValue(it.id)].at },
            // After saving, the new printer keeps the light while the camera steps back.
            spotOf = { id -> if (id == focusId && isRemoving) spotOf(id) + Point3(0f, 0f, 7 * alone.value) else spotOf(id) },
            focusId = if (focusId == NEW_PRINTER && addedId != null) addedId else focusId, zoom = { zoom.value },
            // Only together with the panels, so not while adding a printer or when the video is large
            outline = { if (isSmall || nowFocus?.links.isNullOrEmpty()) 0f else ease(zoom.value) * (1 - alone.value) },
            camera = {
                val target = nowFocus
                if (isSmall && target != null) smallCamera(smallWidth, smallHeight, Look(turn, yaw, pitch, 1f, 0f), target) else camera()
            },
            spin = { spin.floatValue },
            modifier = if (isSmall) {
                Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 18.dp, bottom = 178.dp).size(120.dp, 68.dp)
            } else {
                Modifier.fillMaxSize()
            },
            onFrame = onFrame,
        )
        if (!isSmall) Glow(printers, ::camera, ::spotOf, focus, focusId, { zoom.value }, { alone.value }, { spin.floatValue }, looks)

        // Touches on the room itself
        Box(
            Modifier.fillMaxSize()
                .pointerInput(isArranging, near) {
                    detectDragGestures(
                        onDragStart = { start -> if (isArranging && near == null) printerAt(start)?.let { held = it to spotOf(it) } },
                        onDragEnd = {
                            held?.let { (id, at) -> moveTo(id, nearestSpot(nowSpots, at)) }
                            held = null
                        },
                        onDragCancel = { held = null },
                    ) { change, moved ->
                        change.consume()
                        val k = camera().scale
                        val holding = held
                        when {
                            holding != null -> {
                                val at = camera().underFinger(change.position.x, change.position.y)
                                val highest = nowSpots.maxOf { it.at.z } + 10
                                held = holding.first to Point3(at.x.coerceIn(-42f, 42f), 34f, (at.z - 23).coerceIn(75f, highest))
                            }
                            near == null -> turn = (turn - moved.x / k * 0.004f).coerceIn(-0.4f, 0.4f)
                            panel == null -> {
                                yaw = (yaw - moved.x / k * 0.008f).coerceIn(-0.5f, 0.5f)
                                pitch = (pitch + moved.y / k * 0.006f).coerceIn(-0.05f, 0.45f)
                            }
                        }
                    }
                }
                .pointerInput(isArranging, near) {
                    detectTapGestures { tap ->
                        if (near == null && !isArranging) printerAt(tap)?.let(::enter) else if (panel != null) leave()
                    }
                },
        )

        if (near == null) {
            RoomLabels(printers, spots, places, isArranging, ::camera, ::spotOf, held?.first, alpha = { 1 - zoom.value }, ::startAdding) { id ->
                if (!isArranging) enter(id) else {
                    val from = places.getValue(id)
                    (1..spots.size).map { (from + it) % spots.size }.firstOrNull { it !in takenSpots }?.let { moveTo(id, it) }
                }
            }
            RoomHeader(isArranging, canArrange = printers.isNotEmpty()) { isArranging = !isArranging }
            Text(
                when {
                    pages == null -> ""
                    printers.isEmpty() -> "Tap a free spot to add your first printer."
                    isArranging -> "Drag a printer to another spot"
                    else -> "Tap a printer to zoom in. Drag to look around."
                },
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 22.dp),
                color = Color(0xFFD5DBDF), style = textStyle(15, 20), textAlign = TextAlign.Center,
            )
        }

        val seenAlone = { alone.value * ((zoom.value - 0.55f) / 0.45f).coerceIn(0f, 1f) }
        if (page != null && near != null && isRemoving) {
            RemovePanel(page, seenAlone, { askTop.floatValue = it }, onKeep = ::leave) { editActions.remove(page.id) }
            HeaderBar("Remove printer", page.name, ::leave) {}
        } else if (page != null && near != null && isAlone) {
            OfflinePanel(
                page, seenAlone, { askTop.floatValue = it },
                onChange = { field ->
                    showSide(isBack = true)
                    panel = PanelName.Print
                    editActions.edit(page.id, field)
                },
                onDetails = {
                    showSide(isBack = true)
                    panel = PanelName.Print
                },
                onRetry = actionsFor(page.id).retry,
            )
        }

        if (page != null && focus != null && !isRemoving && (near != null || zoom.value > 0.55f)) {
            val video = rememberVideo(page.camera)
            if (isSmall) {
                Box(Modifier.statusBarsPadding().padding(top = 68.dp).fillMaxWidth()) { Video(page.camera, video, actionsFor(page.id).retryCamera, isLarge = true) }
            }
            NearPanels(
                page, focus, panel, isSmall, ::camera, { zoom.value * (1 - alone.value) }, { close.value }, { time.floatValue }, { spin.floatValue * 5 },
                canTouch = !isAlone && near != null, card = remember { CardTurn(flip, scope) { turnCard(it) } }, form = editForm, actions = editActions,
                onOpen = { panel = it; isVideoLarge = false },
                onRemove = {
                    isRemoving = true
                    isVideoLarge = false
                    panel = null
                },
            )
            if (near != null) {
                NearHeader(page, onBack = ::leave, onLog = { isLogOpen = true })
                if (!page.isOnline && panel != null && !isTurned) {
                    Button3("See the connection log", Modifier.align(Alignment.Center).padding(top = 180.dp)) { isLogOpen = true }
                }
                if (page.isOnline) NearControls(
                    page, video, panel, isSmall, shownLayer, canSwitch = !isTurned,
                    onSwap = { isVideoLarge = !isVideoLarge; panel = null },
                    onSwitch = { panel = if (panel == PanelName.Print) PanelName.Ams else PanelName.Print },
                    onLayer = { shownLayer = it; if (it != null) { panel = null; isVideoLarge = false } },
                    actions = actionsFor(page.id),
                )
            }
        }
        if (near == NEW_PRINTER) {
            val seen = { ((zoom.value - 0.55f) / 0.45f).coerceIn(0f, 1f) }
            AddLink(::camera, { spots[newSpot].at }, { panelTop.floatValue }, seen)
            AddPanel(form, addActions, { time.floatValue }, seen) { panelTop.floatValue = it }
            HeaderBar("Add printer", newModel?.let { "Found: ${it.label}" } ?: "On your ${if (newSpot < 2) "bench" else "shelf"}", ::leave) {}
        }
        if (isLogOpen && page != null) LogSheet(page.state.log, onRetry = { actionsFor(page.id).retry() }.takeIf { !page.isOnline }) { isLogOpen = false }
    }
}

// ── The room ─────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun RoomHeader(isArranging: Boolean, canArrange: Boolean, onArrange: () -> Unit) = Row(
    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text("Workshop", color = INK, style = textStyle(28, 36, 600))
    if (canArrange) Text(
        if (isArranging) "Done" else "Arrange",
        Modifier.clip(RoundedCornerShape(12.dp)).background(if (isArranging) AMBER_INK else Color(0xFF15181B))
            .clickable(role = Role.Button, onClick = onArrange).padding(horizontal = 16.dp, vertical = 12.dp),
        color = if (isArranging) Color(0xFF1E1400) else INK, style = textStyle(15, 20, 600),
    )
}

/** The names of the printers, and "Add printer" on the free spots. */
@Composable
private fun RoomLabels(
    printers: List<PrinterPage>, spots: List<Spot>, places: Map<Long, Int>, isArranging: Boolean, camera: () -> RoomCamera,
    spotOf: (Long) -> Point3, heldId: Long?, alpha: () -> Float, onAdd: (Int) -> Unit, onTap: (Long) -> Unit,
) {
    val free = spots.withIndex().filter { it.index !in places.values }
    // Labels on a shelf go above an open printer, or over the empty lower part of a closed one, so they don't cover
    // an AMS on the level below.
    val points: List<() -> Point3> = printers.map { page ->
        {
            val at = spotOf(page.id)
            val middle = if (heldId == page.id) at.x else spots[places.getValue(page.id)].middle
            Point3(middle, at.y + 20, if (at.z > 120) at.z + (if (page.isOpen) 52 else 0) + 9 else at.z - 14)
        }
    } + free.map { (_, spot) -> { Point3(spot.middle, spot.at.y + 20, spot.at.z + 9) } }
    Layout(
        content = {
            for (page in printers) Label(0.88f, onClick = { onTap(page.id) }) {
                Text(page.name, color = INK, style = textStyle(16, 20, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val percent = page.shortPercent.takeIf { !isArranging }
                val color = if (page.isOnline && !isArranging) Color(0xFFFFC567) else SOFT_INK
                Row {
                    Text(
                        if (isArranging) "Tap to move" else page.shortStatus, Modifier.weight(1f, fill = false),
                        color = color, style = textStyle(14, 18), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (percent != null) Text(", $percent", color = color, style = textStyle(14, 18), maxLines = 1)
                }
            }
            for ((index, _) in free) Label(0.6f, onClick = { if (!isArranging) onAdd(index) }) {
                Text(if (isArranging) "Free spot" else "Add printer", color = INK, style = textStyle(15, 20, 500), maxLines = 1)
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val labels = measurables.map { it.measure(Constraints()) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Reading the camera only here means that moving it places the labels again, without rebuilding them.
            val view = camera()
            labels.forEachIndexed { index, label ->
                val (x, y) = view.project(points[index]()) ?: return@forEachIndexed
                label.placeWithLayer((x - label.width / 2f).roundToInt(), (y - label.height / 2f).roundToInt()) { this.alpha = alpha() }
            }
        }
    }
}

@Composable
private fun Label(darkness: Float, onClick: () -> Unit, content: @Composable () -> Unit) = Column(
    Modifier.widthIn(min = 44.dp, max = 168.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
        .background(Color(0xFF0B0E10).copy(alpha = darkness)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 5.dp),
    Arrangement.Center, Alignment.CenterHorizontally,
) { content() }

/** The hot nozzles, and the lines from the printer to its panels. */
@Composable
private fun Glow(
    printers: List<PrinterPage>, camera: () -> RoomCamera, spotOf: (Long) -> Point3, focus: Focus?, focusId: Long?,
    zoom: () -> Float, alone: () -> Float, spin: () -> Float, looks: List<PrinterLook>,
) = Canvas(Modifier.fillMaxSize()) {
    val view = camera()
    val near = ease(zoom())
    looks.forEachIndexed { i, look ->
        if (!look.isMoving || !printers[i].isOnline) return@forEachIndexed
        val seen = if (look.id == focusId) 1f else 1 - near
        if (seen < 0.05f) return@forEachIndexed
        if (look.id == focusId && alone() > 0) return@forEachIndexed // it may be lifted
        val (x, y) = view.project(spotOf(look.id) + Motion(look, spin()).nozzle) ?: return@forEachIndexed
        val radius = 5 * view.focal / 140 * mix(0.5f, 1f, near)
        val hot = Brush.radialGradient(
            0f to Color(1f, 0.94f, 0.8f, 0.9f * seen), 0.3f to Color(1f, 0.7f, 0.24f, 0.5f * seen), 1f to Color(1f, 0.7f, 0.24f, 0f),
            center = Offset(x, y), radius = radius,
        )
        drawCircle(hot, radius, Offset(x, y))
    }
    val shown = near * (1 - alone())
    if (shown > 0) for ((from, to, color) in focus?.links.orEmpty()) {
        val a = view.project(from) ?: continue
        val b = view.project(to) ?: continue
        drawLine(Color(color).copy(alpha = shown), Offset(a.first, a.second), Offset(b.first, b.second), 1.6f * view.scale)
    }
}

// ── One printer ──────────────────────────────────────────────────────────────────────────────────

/** Turning the print card, by a swipe or by its button. */
private class CardTurn(private val flip: Animatable<Float, AnimationVector1D>, private val scope: CoroutineScope, private val turnTo: (Int) -> Unit) {
    val angle get() = flip.value * PI.toFloat()
    val isMoving get() = flip.isRunning || flip.value != flip.value.roundToInt().toFloat()

    fun turn() = turnTo(flip.targetValue.roundToInt() - 1)

    // Where the finger has turned it to. The card itself follows a moment later, too late for [letGo] after a quick swipe.
    private var held = 0f

    fun grab() {
        held = flip.value
    }

    /** The card follows the finger. [amount] is in half turns. */
    fun drag(amount: Float) {
        held -= amount
        val to = held
        scope.launch { flip.snapTo(to) }
    }

    /** Goes on to the nearest side. A quick swipe helps it over the edge. */
    fun letGo(speed: Float) = turnTo((held - (speed * 0.15f).coerceIn(-0.45f, 0.45f)).roundToInt())
}

/** 180 dp is about as wide as the card looks, and turns it once. */
@Composable
private fun Modifier.cardSwipe(card: CardTurn): Modifier {
    val whole = 180 * LocalDensity.current.density
    return draggable(
        rememberDraggableState { card.drag(it / whole) }, Orientation.Horizontal,
        onDragStarted = { card.grab() }, onDragStopped = { card.letGo(it / whole) },
    )
}

@Composable
private fun BoxScope.NearPanels(
    page: PrinterPage, focus: Focus, open: PanelName?, isFlat: Boolean, camera: () -> RoomCamera, zoom: () -> Float, close: () -> Float,
    time: () -> Float, turn: () -> Float, canTouch: Boolean, card: CardTurn, form: EditPrinterUiState, actions: EditActions,
    onOpen: (PanelName) -> Unit, onRemove: () -> Unit,
) {
    val density = LocalDensity.current.density
    val scale = camera().scale
    // Below the video, which starts under the header and is 9/16 as high as it's wide
    val below = WindowInsets.statusBars.getTop(LocalDensity.current) + 86 * density + camera().width * 9 / 16
    val showsBack by remember(card) { derivedStateOf { isBack(card.angle) } }
    val isCardStill by remember(card, close) { derivedStateOf { close() == 1f && !card.isMoving } }
    for ((name, panel) in listOf(PanelName.Print to focus.print, PanelName.Ams to focus.ams)) {
        if (panel == null) continue
        val isOpen = open == name
        val isCard = name == PanelName.Print
        val hasDetails = isCard && showsBack
        // Next to the large video, the panels lie flat below it.
        fun matrix(): FloatArray? = if (!isFlat) camera().matrixFor(if (isCard) panel.turned(card.angle) else panel) else {
            val k = 0.514f
            val thin = if (isCard) abs(cos(card.angle)) else 1f
            floatArrayOf(k * thin, 0f, (if (isCard) 12 + k * PANEL_WIDTH / 2 * (1 - thin) else 198f) * scale, 0f, k, below, 0f, 0f, 1f)
        }
        FloatingSheet(
            panel.height, scale, ::matrix,
            alpha = {
                // The panel you are not looking at fades out of the way.
                val shown = if (open != null && !isOpen) (1 - close() * 2).coerceAtLeast(0f) else 1f
                if (isCard && abs(cos(card.angle)) < 0.02f) 0f else if (isFlat) 1f else shown * ((zoom() - 0.55f) / 0.45f).coerceIn(0f, 1f)
            },
            modifier = if (isOpen) Modifier else Modifier.clearAndSetSemantics {},
            isStill = isOpen && hasDetails && isCardStill,
        ) {
            when (name) {
                PanelName.Print -> when {
                    isOpen && hasDetails -> DetailsOpen(page, form, isCardStill, actions, time, onTurn = card::turn, onRemove)
                    hasDetails -> DetailsFar(page)
                    isOpen -> PrintPanelOpen(page, time)
                    else -> PrintPanelFar(page)
                }
                PanelName.Ams -> if (isOpen) AmsPanelOpen(page, time, turn) else AmsPanelFar(page)
            }
        }
        // What you can touch is a plain box around where the panel ends up on the screen.
        fun corners(left: Float, top: Float, right: Float, bottom: Float): () -> List<Offset>? = {
            matrix()?.let { m -> listOf(left to top, right to top, left to bottom, right to bottom).map { (x, y) -> m.apply(x * scale, y * scale) } }
        }
        val whole = corners(0f, 0f, PANEL_WIDTH, panel.height)
        val swipe = if (isCard) Modifier.cardSwipe(card) else Modifier
        if (open == null && canTouch) {
            TouchBox(
                whole, swipe,
                label = when {
                    hasDetails -> "Printer details. Zoom in"
                    isCard -> "Print data: ${listOfNotNull(page.shortStatus, page.shortPercent).joinToString()}. Zoom in"
                    else -> "${page.amsName} data. Zoom in"
                },
            ) { onOpen(name) }
            if (hasDetails) for ((field, top, bottom) in DETAIL_ZONES) TouchBox(
                corners(0f, top, PANEL_WIDTH, bottom), swipe, if (field == null) "Remove printer" else "Change the ${field.label}",
            ) {
                if (field == null) onRemove() else {
                    onOpen(name)
                    actions.edit(page.id, field)
                }
            }
            if (isCard && page.isOnline) TouchBox(
                if (hasDetails) corners(270f, 8f, 338f, 74f) else corners(270f, 66f, 338f, 126f), swipe, if (hasDetails) "Show the print" else "Show the printer’s details",
                least = 48 * density, onClick = card::turn,
            )
        } else if (isOpen && isCard && !hasDetails && canTouch) {
            // Straight ahead, the card can be turned as well. A tap goes back, like anywhere else.
            Box(Modifier.fillMaxSize()) { SwipeBox(whole, swipe) }
        }
    }
}

private fun FloatArray.apply(x: Float, y: Float): Offset {
    val w = this[6] * x + this[7] * y + this[8]
    return Offset((this[0] * x + this[1] * y + this[2]) / w, (this[3] * x + this[4] * y + this[5]) / w)
}

@Composable
private fun TouchBox(corners: () -> List<Offset>?, modifier: Modifier, label: String, least: Float = 0f, onClick: () -> Unit) = Placed(corners, least) {
    Box(modifier.semantics { contentDescription = label }.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick))
}

@Composable
private fun SwipeBox(corners: () -> List<Offset>?, modifier: Modifier) = Placed(corners, 0f) { Box(modifier) }

/** Puts [content] over the box on the screen that holds all [corners], and makes it at least [least] pixels wide and high. */
@Composable
private fun Placed(corners: () -> List<Offset>?, least: Float, content: @Composable () -> Unit) = Layout(content) { measurables, constraints ->
    val points = corners()
    fun edges(of: (Offset) -> Float): Pair<Float, Float> {
        val from = points?.minOf(of) ?: 0f
        val to = points?.maxOf(of) ?: 0f
        val more = if (points == null) 0f else ((least - (to - from)) / 2).coerceAtLeast(0f)
        return from - more to to + more
    }
    val (left, right) = edges { it.x }
    val (top, bottom) = edges { it.y }
    val box = measurables.single().measure(
        Constraints.fixed(
            (right - left).roundToInt().coerceIn(0, 20_000), (bottom - top).roundToInt().coerceIn(0, 20_000),
        ),
    )
    layout(constraints.maxWidth, constraints.maxHeight) { box.place(left.roundToInt(), top.roundToInt()) }
}

@Composable
private fun NearHeader(page: PrinterPage, onBack: () -> Unit, onLog: () -> Unit) =
    HeaderBar(page.name, page.longStatus, onBack) { Button3("Log", onClick = onLog) }

@Composable
private fun HeaderBar(title: String, status: String, onBack: () -> Unit, action: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().background(Brush.verticalGradient(0.6f to Color(0xF2101417), 1f to Color(0x00101417)))
        .statusBarsPadding().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 14.dp),
    Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onBack), Alignment.Center) {
        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back", tint = INK)
    }
    Column(Modifier.weight(1f)) {
        Text(title, color = INK, style = textStyle(20, 26, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(status, color = SOFT_INK, style = textStyle(15, 20), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    action()
}

@Composable
private fun Button3(text: String, modifier: Modifier = Modifier, background: Color = Color(0xCC333A41), ink: Color = INK, onClick: () -> Unit) = Text(
    text,
    modifier.clip(RoundedCornerShape(12.dp)).background(background).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
    color = ink, style = textStyle(15, 20, 600), maxLines = 1,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.NearControls(
    page: PrinterPage, video: ImageBitmap?, panel: PanelName?, isVideoLarge: Boolean, shownLayer: Int?, canSwitch: Boolean, onSwap: () -> Unit, onSwitch: () -> Unit,
    onLayer: (Int?) -> Unit, actions: PrinterActions,
) {
    if (panel == null) Box(
        Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 176.dp).size(124.dp, 72.dp)
            .then(if (isVideoLarge) Modifier else Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFF07090A)))
            .border(2.dp, INK, RoundedCornerShape(14.dp))
            .semantics { contentDescription = if (isVideoLarge) "Make the 3D printer big" else "Make the live video big" }
            .clickable(role = Role.Button, onClick = onSwap),
    ) {
        if (!isVideoLarge) Video(page.camera, video, actions.retryCamera, isLarge = false)
        Box(
            Modifier.align(Alignment.BottomEnd).padding(6.dp).size(26.dp).background(Color(0xD10B0E10), RoundedCornerShape(8.dp)), Alignment.Center,
        ) {
            LineIcon(18, 2.2f) {
                moveTo(4f, 9f); lineTo(19f, 9f); moveTo(15f, 5f); lineTo(19f, 9f); lineTo(15f, 13f)
                moveTo(20f, 16f); lineTo(5f, 16f); moveTo(9f, 12f); lineTo(5f, 16f); lineTo(9f, 20f)
            }
        }
    }
    if (panel != null && page.hasAms && canSwitch) Text(
        if (panel == PanelName.Print) "Go to the ${page.amsName}" else "Go to the print",
        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 170.dp).clip(RoundedCornerShape(14.dp))
            .background(Color(0xF220252A)).border(1.5.dp, Color(0x61C8DAE6), RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onSwitch).padding(horizontal = 18.dp, vertical = 14.dp),
        color = INK, style = textStyle(16, 20, 600),
    )

    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Color(0x00101417), 0.4f to Color(0xEB101417)))
            .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp),
        Arrangement.spacedBy(5.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(36.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(
                when {
                    page.print is PrintViewState.Loading -> page.print.message
                    page.print is PrintViewState.Failed -> page.print.reason
                    shownLayer != null -> "Showing layer $shownLayer of ${page.layers}"
                    page.isPrinting -> "Layer ${page.layer} of ${page.layers}"
                    else -> "Nothing is printing"
                },
                Modifier.weight(1f), color = INK, style = textStyle(15, 18, 500), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (page.print is PrintViewState.Failed) SmallAmber("Try again", actions.retryPrint)
            else if (shownLayer != null) SmallAmber("Back to live") { onLayer(null) }
        }
        val last = page.layers.coerceAtLeast(2)
        Slider(
            value = (shownLayer ?: page.layer).toFloat().coerceIn(1f, last.toFloat()),
            onValueChange = { onLayer(it.roundToInt()) },
            enabled = page.hasShape,
            valueRange = 1f..last.toFloat(),
            modifier = Modifier.fillMaxWidth().height(32.dp).semantics { contentDescription = "Layer to show" },
            thumb = { Box(Modifier.size(18.dp).background(if (page.hasShape) AMBER_INK else Color(0xFF7C8790), RoundedCornerShape(50))) },
            track = { state ->
                // The slider leaves half a thumb free on both sides. The line fills those too, like in the design.
                Canvas(Modifier.fillMaxWidth().height(7.dp)) {
                    val extra = 9.dp.toPx()
                    val round = CornerRadius(size.height / 2)
                    val part = ((state.value - 1) / (last - 1f)).coerceIn(0f, 1f)
                    drawRoundRect(Color(0xFF5A636B), Offset(-extra, 0f), Size(size.width + 2 * extra, size.height), round)
                    drawRoundRect(if (page.hasShape) AMBER_INK else Color(0xFF7C8790), Offset(-extra, 0f), Size(extra + size.width * part, size.height), round)
                }
            },
            colors = SliderDefaults.colors(),
        )
        // TODO: these don't send anything yet, so they're switched off.
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Control(if (page.isPaused) "Resume" else "Pause", INK, Color(0xFF15181B), Modifier.weight(1f)) {
                drawRect(it, Offset(6f, 4f), Size(4f, 16f))
                drawRect(it, Offset(14f, 4f), Size(4f, 16f))
            }
            Control("Stop", Color(0xF2333A41), Color(0xFFFFB3A3), Modifier.weight(1f)) {
                drawRoundRect(it, Offset(5f, 5f), Size(14f, 14f), CornerRadius(2f))
            }
            Control("Light", Color(0xF2333A41), INK, Modifier.weight(1f)) {
                val bulb = Path().apply {
                    moveTo(9f, 18f); lineTo(15f, 18f); moveTo(10f, 21f); lineTo(14f, 21f)
                    moveTo(8.5f, 15f); cubicTo(3.5f, 11f, 6f, 4f, 12f, 4f); cubicTo(18f, 4f, 20.5f, 11f, 15.5f, 15f); close()
                }
                drawPath(bulb, it, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
private fun SmallAmber(text: String, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(RoundedCornerShape(12.dp)).background(AMBER_INK).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    color = Color(0xFF1E1400), style = textStyle(15, 20, 600),
)

@Composable
private fun Control(label: String, background: Color, ink: Color, modifier: Modifier, icon: DrawScope.(Color) -> Unit) = Column(
    modifier.height(60.dp).alpha(0.45f).clip(RoundedCornerShape(16.dp)).background(background)
        .clearAndSetSemantics { contentDescription = "$label, not available yet" },
    Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Canvas(Modifier.size(22.dp)) { scale(size.width / 24, Offset.Zero) { icon(ink) } }
    Text(label, color = ink, style = textStyle(15, 18, 600))
}

@Composable
private fun LineIcon(size: Int, width: Float, draw: Path.() -> Unit) = Canvas(Modifier.size(size.dp)) {
    scale(this.size.width / 24, Offset.Zero) {
        drawPath(Path().apply(draw), INK, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Keeps the previous picture until the new one is decoded, so it doesn't flicker. */
@Composable
private fun rememberVideo(camera: CameraState): ImageBitmap? {
    val jpeg = (camera as? CameraState.Live)?.jpeg
    val picture by produceState<ImageBitmap?>(null, jpeg, camera is CameraState.Live) {
        if (jpeg == null) {
            value = null
            return@produceState
        }
        val decoded = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }
        if (decoded != null) value = decoded.asImageBitmap()
    }
    return picture
}

@Composable
private fun Video(camera: CameraState, picture: ImageBitmap?, onRetry: () -> Unit, isLarge: Boolean) = Box(
    if (isLarge) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize(), Alignment.Center,
) {
    if (picture != null) {
        Image(picture, contentDescription = "Live video of the printer", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        return@Box
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val text = when {
            camera is CameraState.Failed && isLarge -> camera.reason
            camera is CameraState.Failed -> "No video"
            else -> if (isLarge) "Waiting for the video…" else "Video…"
        }
        Text(text, Modifier.padding(horizontal = 16.dp), color = SOFT_INK, style = textStyle(14, 18), textAlign = TextAlign.Center)
        if (isLarge && camera is CameraState.Failed && camera.canRetry) Button3("Try again", Modifier.padding(top = 12.dp), onClick = onRetry)
    }
}

@Composable
private fun LogSheet(log: List<LogLine>, onRetry: (() -> Unit)?, onClose: () -> Unit) = Box(
    Modifier.fillMaxSize().background(Color(0xB307090A)).clickable(interactionSource = null, indication = null, onClickLabel = "Close", onClick = onClose),
    Alignment.BottomCenter,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Color(0xFF20252A))
            .clickable(interactionSource = null, indication = null) {}.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Connection log", color = INK, style = textStyle(20, 28, 600))
            Row {
                if (onRetry != null) Text("Try again", Modifier.clickable(onClick = onRetry).padding(12.dp), color = AMBER_INK, style = textStyle(16, 24, 500))
                Text("Close", Modifier.clickable(onClick = onClose).padding(12.dp), color = AMBER_INK, style = textStyle(16, 24, 500))
            }
        }
        val list = rememberLazyListState(initialFirstVisibleItemIndex = log.lastIndex.coerceAtLeast(0))
        LazyColumn(Modifier.heightIn(max = 460.dp), list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(log, key = { it.id }) { line ->
                Column {
                    val arrow = when (line.entry.direction) {
                        Direction.Sent -> "→ "
                        Direction.Received -> "← "
                        Direction.Local -> ""
                    }
                    Text(arrow + line.entry.description, color = INK, style = textStyle(16, 22, 500))
                    if (line.entry.hex.isNotEmpty()) Text(line.entry.hex, color = Color(0xFFA9B2BA), style = textStyle(13, 18, font = FontFamily.Monospace))
                }
            }
        }
    }
}

/** White clock and battery icons while this page is showing. */
@Composable
private fun LightSystemIcons() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val before = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = before.first
            bars.isAppearanceLightNavigationBars = before.second
        }
    }
}
