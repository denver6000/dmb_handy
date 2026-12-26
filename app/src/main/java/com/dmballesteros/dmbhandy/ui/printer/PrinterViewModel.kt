package com.dmballesteros.dmbhandy.ui.printer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.printer.CannotConnect
import com.dmballesteros.dmbhandy.data.printer.PrinterRepository
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.navigation.PrinterRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val MAX_LOG_LINES = 200

enum class ConnectionStatus { Disconnected, Connecting, Connected, Disconnecting }

data class LogLine(val id: Long, val entry: TraceEntry)

data class PrinterUiState(
    val name: String = "",
    val status: ConnectionStatus = ConnectionStatus.Disconnected,
    /** Null unless connected, so the page never shows values that may be out of date. */
    val printer: PrinterStatus? = null,
    val log: List<LogLine> = emptyList(),
) {
    fun withStatus(new: ConnectionStatus): PrinterUiState {
        // The login may finish just after the user pressed Disconnect.
        val isTooLate = status == ConnectionStatus.Disconnecting && new == ConnectionStatus.Connected
        return if (isTooLate) this else copy(status = new, printer = printer.takeIf { new == ConnectionStatus.Connected })
    }

    fun withPrinter(new: PrinterStatus): PrinterUiState {
        val connected = withStatus(ConnectionStatus.Connected)
        return if (connected.status == ConnectionStatus.Connected) connected.copy(printer = new) else connected
    }

    fun withLogEntry(entry: TraceEntry): PrinterUiState {
        val nextId = (log.lastOrNull()?.id ?: 0) + 1
        return copy(log = (log + LogLine(nextId, entry)).takeLast(MAX_LOG_LINES))
    }
}

/** One printer: its live status, and a log of every packet. */
@HiltViewModel
class PrinterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val profiles: PrinterProfileRepository,
    private val printers: PrinterRepository,
) : ViewModel() {
    // Navigation stores each route argument under its property name.
    private val profileId: Long = checkNotNull(savedStateHandle[PrinterRoute::profileId.name])

    private val _state = MutableStateFlow(PrinterUiState())
    val state = _state.asStateFlow()

    private var connection: Job? = null

    init {
        viewModelScope.launch {
            val profile = profiles.get(profileId)
            if (profile != null) _state.update { it.copy(name = profile.name) }
        }
    }

    fun connect() {
        if (_state.value.status != ConnectionStatus.Disconnected) return
        setStatus(ConnectionStatus.Connecting)
        connection = viewModelScope.launch {
            try {
                printers.status(profileId, onTrace = ::log).collect { status ->
                    _state.update { it.withPrinter(status) }
                }
            } catch (problem: CannotConnect) {
                note(problem.explain())
            } catch (failure: MqttFailure) {
                note(failure.explain())
            } finally {
                note("Disconnected")
                setStatus(ConnectionStatus.Disconnected)
            }
        }
    }

    fun disconnect() {
        val running = connection?.takeIf { it.isActive } ?: return
        setStatus(ConnectionStatus.Disconnecting)
        running.cancel()
    }

    private fun setStatus(status: ConnectionStatus) = _state.update { it.withStatus(status) }

    private fun note(text: String) = log(TraceEntry(TraceEntry.Direction.Local, text))

    private fun log(entry: TraceEntry) = _state.update { it.withLogEntry(entry) }
}

private fun CannotConnect.explain() = when (this) {
    is CannotConnect.NotSaved -> "This printer is no longer saved"
    is CannotConnect.NeedsAccessCode -> "Enter the access code again: the saved one can't be read"
}

internal fun MqttFailure.explain() = when (this) {
    is MqttFailure.Unreachable -> "Can't reach the printer. Check its IP address and that both are on the same network."
    is MqttFailure.UntrustedCertificate -> "Stopped before login: the secure connection failed. (${cause?.message})"
    is MqttFailure.WrongPrinter -> "Stopped before login: that printer is ${foundSerial ?: "unnamed"}, not this one."
    is MqttFailure.LoginRefused -> "The printer refused the login (code $resultCode). Check the access code."
    is MqttFailure.ClosedDuringLogin -> "The printer closed the connection during login. The access code is probably wrong."
    is MqttFailure.SubscriptionRefused -> "The printer refused to send its status."
    is MqttFailure.InvalidPacket -> "The printer sent something unexpected. (${cause?.message})"
    is MqttFailure.ConnectionLost -> "The connection was lost."
}
