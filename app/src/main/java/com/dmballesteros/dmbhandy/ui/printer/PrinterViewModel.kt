package com.dmballesteros.dmbhandy.ui.printer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmballesteros.dmbhandy.data.files.DownloadFailure
import com.dmballesteros.dmbhandy.data.gcode.PrintMesh
import com.dmballesteros.dmbhandy.data.gcode.PrintShape
import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.printer.BambuProtocol
import com.dmballesteros.dmbhandy.data.printer.CannotConnect
import com.dmballesteros.dmbhandy.data.printer.PrintCommand
import com.dmballesteros.dmbhandy.data.printer.PrintJob
import com.dmballesteros.dmbhandy.data.printer.PrinterRepository
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.data.printer.ShapeProgress
import com.dmballesteros.dmbhandy.data.printer.reconnecting
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

private const val MAX_LOG_LINES = 200

// Long enough to survive turning the phone, so that doesn't reconnect the camera.
private const val CAMERA_LINGER_MILLIS = 5_000L

// Status is small, so it may stay longer. This is also how often we may ask for the full status, so
// after a disconnect we can usually ask again as soon as the page is back.
private const val STATUS_LINGER_MILLIS = 5 * 60 * 1000L

// The printer's reports can be a few seconds apart.
private const val LIGHT_LIMIT_MILLIS = 5_000L

// It may first finish a move. How long that takes on a real printer isn't known yet.
private const val PRINT_LIMIT_MILLIS = 15_000L

/** What the user can do about a problem with the connection. */
enum class ProblemKind { Unreachable, WrongPrinter, WrongCode, Other }

enum class ConnectionStatus { Disconnected, Connecting, Connected, Disconnecting }

data class LogLine(val id: Long, val entry: TraceEntry)

data class PrinterUiState(
    val name: String = "",
    val status: ConnectionStatus = ConnectionStatus.Disconnected,
    /** Null unless connected, so the page never shows values that may be out of date. */
    val printer: PrinterStatus? = null,
    /** Why there is no connection, if we know. */
    val problem: String? = null,
    val problemKind: ProblemKind = ProblemKind.Other,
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

sealed interface CameraState {
    data object Off : CameraState
    data object Connecting : CameraState
    class Live(val jpeg: ByteArray) : CameraState
    class Failed(val reason: String, val canRetry: Boolean = true) : CameraState
}

/** The 3D view of what is printing. */
sealed interface PrintViewState {
    /** Nothing is printing. */
    data object None : PrintViewState
    class Loading(val message: String) : PrintViewState
    class Ready(val shape: PrintShape, val mesh: PrintMesh) : PrintViewState
    class Failed(val reason: String) : PrintViewState
}

/** One printer: its live status and camera, and a log of every packet. Connects while the page is open. */
@HiltViewModel(assistedFactory = PrinterViewModel.Factory::class)
class PrinterViewModel @AssistedInject constructor(
    @Assisted private val profileId: Long,
    private val profiles: PrinterProfileRepository,
    private val printers: PrinterRepository,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(profileId: Long): PrinterViewModel
    }

    /** Only the open connection listens to this. Without one a command is lost, so it can't arrive minutes later. */
    private val commands = MutableSharedFlow<String>()

    private val _state = MutableStateFlow(PrinterUiState(status = ConnectionStatus.Connecting))
    private val connectionAttempts = MutableStateFlow(0)

    /** Watching this is what keeps the printer connected. */
    val state: StateFlow<PrinterUiState> = channelFlow {
        launch { connectionAttempts.collectLatest { stayConnected() } }
        _state.collect { send(it) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STATUS_LINGER_MILLIS), _state.value)

    private val cameraAttempts = MutableStateFlow(0)

    /** Runs while the printer is connected and the page is visible, since pictures use a lot of data. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val camera: StateFlow<CameraState> =
        combine(_state.map { it.status == ConnectionStatus.Connected }.distinctUntilChanged(), cameraAttempts) { isOn, _ -> isOn }
            .flatMapLatest { isOn -> if (isOn) watchCamera() else flowOf(CameraState.Off) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(CAMERA_LINGER_MILLIS), CameraState.Off)

    private val printAttempts = MutableStateFlow(0)

    /**
     * Downloads the G-code once for each print. A short drop in the connection doesn't start that again, and a
     * download that fails isn't repeated by itself, to leave the printer alone while it prints.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val print: StateFlow<PrintViewState> =
        combine(
            // Right after connecting we don't know yet whether something prints.
            _state.mapNotNull { it.printer }.filter { it.printState != null }.map { it.job }.distinctUntilChanged(),
            printAttempts,
        ) { job, _ -> job }
            .flatMapLatest { job -> if (job != null) loadPrint(job) else flowOf(PrintViewState.None) }
            .stateIn(viewModelScope, SharingStarted.Lazily, PrintViewState.None)

    init {
        viewModelScope.launch {
            val profile = profiles.get(profileId)
            if (profile != null) _state.update { it.copy(name = profile.name) }
        }
    }

    /** For problems that don't go away by themselves. The others are retried without this. */
    fun retry() = connectionAttempts.update { it + 1 }

    /** Switches the light inside the printer. True once it says that it did. */
    suspend fun switchLight(isOn: Boolean): Boolean = send(BambuProtocol.light(isOn), LIGHT_LIMIT_MILLIS) { it.isLightOn == isOn }

    /** Pauses, resumes or stops the print. True once the printer says that it did. */
    suspend fun control(command: PrintCommand): Boolean = send(BambuProtocol.print(command), PRINT_LIMIT_MILLIS, command::isDone)

    /**
     * Sends a command once, and waits until the printer's own status shows the result. MQTT without confirmations
     * doesn't tell us whether a message arrived.
     */
    private suspend fun send(command: String, limitMillis: Long, isDone: (PrinterStatus) -> Boolean): Boolean {
        if (_state.value.printer == null) return false
        return withTimeoutOrNull(limitMillis) {
            commands.emit(command)
            _state.first { it.printer?.let(isDone) == true }
        } != null
    }

    /** For a printer that was removed. Closes its connections now, instead of a few minutes after the page is gone. */
    fun forget() = viewModelScope.cancel()

    private suspend fun stayConnected() {
        _state.update { it.withStatus(ConnectionStatus.Connecting).copy(problem = null) }
        try {
            printers.status(profileId, commands, onTrace = ::log)
                .reconnecting { failure, wait ->
                    note("${failure.explain()} Trying again in ${wait / 1000} s")
                    _state.update { it.withStatus(ConnectionStatus.Connecting).copy(problem = failure.explain(), problemKind = failure.kind()) }
                }
                .collect { status -> _state.update { it.withPrinter(status).copy(problem = null) } }
        } catch (problem: CannotConnect) {
            giveUp(problem.explain(), if (problem is CannotConnect.NeedsAccessCode) ProblemKind.WrongCode else ProblemKind.Other)
        } catch (failure: MqttFailure) {
            giveUp(failure.explain(), failure.kind())
        } finally {
            note("Disconnected")
            _state.update { it.withStatus(ConnectionStatus.Disconnected) }
        }
    }

    private fun giveUp(reason: String, kind: ProblemKind) {
        note(reason)
        _state.update { it.copy(problem = reason, problemKind = kind) }
    }

    fun retryCamera() = cameraAttempts.update { it + 1 }

    private fun watchCamera(): Flow<CameraState> = flow {
        emit(CameraState.Connecting)
        val pictures = printers.camera(profileId, onTrace = ::log).reconnecting { failure, wait ->
            note("Camera: ${failure.explain()} Trying again in ${wait / 1000} s")
            emit(CameraState.Connecting) // hides the old picture
        }
        emitAll(pictures.map { CameraState.Live(it) })
    }
        .catch { problem ->
            val reason = when (problem) {
                is CannotConnect -> problem.explain()
                // MQTT accepted the same code, so don't blame the code here.
                is MqttFailure.ClosedDuringLogin -> "The printer closed the camera connection before sending a picture."
                is MqttFailure -> problem.explain()
                else -> throw problem
            }
            note("Camera: $reason")
            emit(CameraState.Failed(reason, canRetry = problem !is CannotConnect.NoCameraSupport))
        }

    fun retryPrint() = printAttempts.update { it + 1 }

    private fun loadPrint(job: PrintJob): Flow<PrintViewState> = flow {
        emit(PrintViewState.Loading("Getting the G-code…"))
        emitAll(
            printers.printShape(profileId, job, onTrace = ::log).map { progress ->
                when (progress) {
                    is ShapeProgress.Downloading ->
                        PrintViewState.Loading("Getting the G-code… %.1f MB".format(progress.bytes / 1e6))
                    ShapeProgress.Reading -> PrintViewState.Loading("Working out the shape…")
                    is ShapeProgress.Ready -> PrintViewState.Ready(progress.shape, progress.mesh)
                    ShapeProgress.Empty -> PrintViewState.Failed("This file has no shape to show.")
                }
            },
        )
    }.catch { problem ->
        val reason = when (problem) {
            is CannotConnect -> problem.explain()
            is DownloadFailure -> problem.explain()
            is MqttFailure.ConnectionLost -> "The connection for files was lost. (${problem.cause?.message})"
            is MqttFailure -> problem.explain()
            is IOException -> "The G-code file can't be read. (${problem.message})"
            else -> throw problem
        }
        note("Files: $reason")
        emit(PrintViewState.Failed(reason))
    }

    private fun note(text: String) = log(TraceEntry(TraceEntry.Direction.Local, text))

    private fun log(entry: TraceEntry) = _state.update { it.withLogEntry(entry) }
}

private fun DownloadFailure.explain() = when (this) {
    is DownloadFailure.NotFound -> "The G-code of this print isn't on the printer's SD card."
    is DownloadFailure.TooLarge -> "The G-code of this print is too large to download."
    is DownloadFailure.Refused -> "The printer won't send the G-code. ($message)"
}

private fun CannotConnect.explain() = when (this) {
    is CannotConnect.NotSaved -> "This printer is no longer saved"
    is CannotConnect.NeedsAccessCode -> "Enter the access code again: the saved one can't be read"
    is CannotConnect.NoCameraSupport -> "The ${model.label} camera isn't supported yet."
}

private fun MqttFailure.kind() = when (this) {
    is MqttFailure.Unreachable -> ProblemKind.Unreachable
    is MqttFailure.WrongPrinter -> ProblemKind.WrongPrinter
    is MqttFailure.LoginRefused, is MqttFailure.ClosedDuringLogin -> ProblemKind.WrongCode
    else -> ProblemKind.Other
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
