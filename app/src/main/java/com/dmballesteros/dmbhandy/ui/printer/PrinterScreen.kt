package com.dmballesteros.dmbhandy.ui.printer

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmballesteros.dmbhandy.R
import com.dmballesteros.dmbhandy.data.gcode.PrintShape
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun PrinterScreen(onBack: () -> Unit, viewModel: PrinterViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val camera by viewModel.camera.collectAsStateWithLifecycle()
    val print by viewModel.print.collectAsStateWithLifecycle()

    PrinterContent(
        state,
        camera,
        print,
        onRetry = viewModel::retry,
        onRetryCamera = viewModel::retryCamera,
        onRetryPrint = viewModel::retryPrint,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrinterContent(
    state: PrinterUiState,
    camera: CameraState,
    print: PrintViewState,
    onRetry: () -> Unit,
    onRetryCamera: () -> Unit,
    onRetryPrint: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.name)
                        Text(
                            state.status.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(Modifier.padding(innerPadding)) {
            val maxValuesHeight = maxHeight * 0.7f
            Column {
                // Scrolls by itself, so several AMS units can't push the log off the page.
                Column(Modifier.heightIn(max = maxValuesHeight).verticalScroll(rememberScrollState())) {
                    if (camera != CameraState.Off) CameraView(camera, onRetryCamera)
                    if (state.printer != null) {
                        PrintView(print, state.printer, onRetryPrint)
                        StatusValues(state.printer, (print as? PrintViewState.Ready)?.shape, Modifier.padding(16.dp))
                        FilamentView(state.printer.ams, state.printer.outsideSpool, Modifier.padding(16.dp))
                    } else {
                        ConnectionProblem(state, onRetry, Modifier.padding(16.dp))
                    }
                }
                HorizontalDivider()
                if (state.log.isNotEmpty()) ConnectionLog(state.log, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CameraView(state: CameraState, onRetry: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            CameraState.Off -> Unit
            CameraState.Connecting -> Text("Waiting for the camera…", color = Color.White)
            is CameraState.Live -> CameraPicture(state.jpeg)
            is CameraState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.reason, Modifier.padding(horizontal = 16.dp), color = Color.White, textAlign = TextAlign.Center)
                if (state.canRetry) TextButton(onClick = onRetry) { Text("Try again", color = Color.White) }
            }
        }
    }
}

/** Keeps showing the previous picture until the new one is decoded, so it doesn't flicker. */
@Composable
private fun CameraPicture(jpeg: ByteArray) {
    val picture by produceState<ImageBitmap?>(null, jpeg) {
        val decoded = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }
        if (decoded != null) value = decoded.asImageBitmap()
    }
    picture?.let { Image(it, contentDescription = "Printer camera", Modifier.fillMaxSize()) }
}

private val ConnectionStatus.label
    get() = when (this) {
        ConnectionStatus.Disconnected -> "Disconnected"
        ConnectionStatus.Connecting -> "Connecting…"
        ConnectionStatus.Connected -> "Connected"
        ConnectionStatus.Disconnecting -> "Disconnecting…"
    }

@Composable
private fun StatusValues(status: PrinterStatus, shape: PrintShape?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusRow("Nozzle", status.nozzleTemp?.let { "${it.roundToInt()} °C" })
        StatusRow("Bed", status.bedTemp?.let { "${it.roundToInt()} °C" })
        StatusRow("Progress", status.progress?.let { "$it%" })
        // The printer's percentage follows time. This one follows the plastic, so it matches the 3D print.
        if (shape != null && status.layer != null) {
            StatusRow("Filament laid down", "${(shape.progressAt(status.layer, status.progress) * 100).roundToInt()}%")
        }
        if (status.layer != null && status.totalLayers != null) {
            StatusRow("Layer", "${status.layer} of ${status.totalLayers}")
        }
        StatusRow("Time left", status.remainingMinutes?.let(::formatMinutes))
    }
}

/** A dash means the printer hasn't told us yet. */
@Composable
internal fun StatusRow(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value ?: "–", style = MaterialTheme.typography.titleMedium)
    }
}

internal fun formatMinutes(minutes: Int) =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

/** Shown in place of the values while there is no connection. */
@Composable
private fun ConnectionProblem(state: PrinterUiState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(state.problem ?: state.status.label, style = MaterialTheme.typography.bodyLarge)
        when {
            state.problem == null -> Unit
            state.status == ConnectionStatus.Connecting -> Text("Trying again…", style = MaterialTheme.typography.bodyLarge)
            else -> TextButton(onClick = onRetry) { Text("Try again") }
        }
    }
}

/** Follows new lines until the user scrolls up, and again once they are back at the bottom. */
@Composable
private fun ConnectionLog(log: List<LogLine>, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    var isFollowing by remember { mutableStateOf(true) }

    LaunchedEffect(isDragged, listState.canScrollForward) {
        if (isDragged) isFollowing = false
        else if (!listState.canScrollForward) isFollowing = true
    }
    LaunchedEffect(log.last().id) {
        if (isFollowing) listState.scrollToItem(log.lastIndex)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(log, key = { it.id }) { LogRow(it.entry) }
    }
}

@Composable
private fun LogRow(entry: TraceEntry) {
    val arrow = when (entry.direction) {
        Direction.Sent -> "→ "
        Direction.Received -> "← "
        Direction.Local -> ""
    }
    Column {
        Text(
            arrow + entry.description,
            style = MaterialTheme.typography.bodyMedium,
            color = when (entry.direction) {
                Direction.Sent -> MaterialTheme.colorScheme.primary
                Direction.Received -> MaterialTheme.colorScheme.tertiary
                Direction.Local -> MaterialTheme.colorScheme.onSurface
            },
        )
        if (entry.hex.isNotEmpty()) {
            Text(
                entry.hex,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview
@Composable
private fun PrinterPreview() {
    val entries = listOf(
        TraceEntry(Direction.Local, "Certificate OK: this is 01P00A000000000"),
        TraceEntry(Direction.Sent, "CONNECT (code hidden)", "10 2c 00 04 4d 51 54 54 04 c2 00 3c"),
        TraceEntry(Direction.Received, "CONNACK: login accepted", "20 02 00 00"),
    )
    DMBHandyTheme {
        PrinterContent(
            state = PrinterUiState(
                name = "Garage P1S",
                status = ConnectionStatus.Connected,
                printer = PrinterStatus(nozzleTemp = 219.8, bedTemp = 60.0, progress = 42, remainingMinutes = 95),
                log = entries.mapIndexed { index, entry -> LogLine(index.toLong(), entry) },
            ),
            camera = CameraState.Connecting,
            print = PrintViewState.Loading("Getting the G-code…"),
            onRetry = {},
            onRetryCamera = {},
            onRetryPrint = {},
            onBack = {},
        )
    }
}
