package com.dmballesteros.dmbhandy.ui.printer

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmballesteros.dmbhandy.R
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme
import kotlin.math.roundToInt

@Composable
fun PrinterScreen(onBack: () -> Unit, viewModel: PrinterViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    PrinterContent(state, onConnect = viewModel::connect, onDisconnect = viewModel::disconnect, onBack = onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrinterContent(
    state: PrinterUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                actions = { ConnectButton(state.status, onConnect, onDisconnect) },
            )
        },
    ) { innerPadding ->
        Column(Modifier.padding(innerPadding)) {
            if (state.printer != null) {
                StatusValues(state.printer, Modifier.padding(16.dp))
            } else {
                Text(state.status.label, Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider()
            if (state.log.isNotEmpty()) ConnectionLog(state.log)
        }
    }
}

private val ConnectionStatus.label
    get() = when (this) {
        ConnectionStatus.Disconnected -> "Disconnected"
        ConnectionStatus.Connecting -> "Connecting…"
        ConnectionStatus.Connected -> "Connected"
        ConnectionStatus.Disconnecting -> "Disconnecting…"
    }

@Composable
private fun StatusValues(status: PrinterStatus, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusRow("Nozzle", status.nozzleTemp?.let { "${it.roundToInt()} °C" })
        StatusRow("Bed", status.bedTemp?.let { "${it.roundToInt()} °C" })
        StatusRow("Progress", status.progress?.let { "$it%" })
        StatusRow("Time left", status.remainingMinutes?.let(::formatMinutes))
    }
}

/** A dash means the printer hasn't told us yet. */
@Composable
private fun StatusRow(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value ?: "–", style = MaterialTheme.typography.titleMedium)
    }
}

internal fun formatMinutes(minutes: Int) =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

@Composable
private fun ConnectButton(status: ConnectionStatus, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    when (status) {
        ConnectionStatus.Disconnected -> TextButton(onClick = onConnect) { Text("Connect") }
        ConnectionStatus.Connecting -> TextButton(onClick = onDisconnect) { Text("Cancel") }
        ConnectionStatus.Connected -> TextButton(onClick = onDisconnect) { Text("Disconnect") }
        ConnectionStatus.Disconnecting -> TextButton(onClick = {}, enabled = false) { Text("Disconnecting") }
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
            onConnect = {},
            onDisconnect = {},
            onBack = {},
        )
    }
}
