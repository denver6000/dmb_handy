package com.dmballesteros.dmbhandy.ui.printer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmballesteros.dmbhandy.data.bare.BareMqtt
import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.SocketConnector
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.printer.BambuProtocol
import com.dmballesteros.dmbhandy.data.printer.PushAllLimiter
import com.dmballesteros.dmbhandy.data.profile.AccessCodeResult
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.navigation.PrinterRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

/** LEARNING VERSION: runs [BareMqtt] on the test page. [PrinterViewModel] is the real one. */
@HiltViewModel
class BareMqttViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val profiles: PrinterProfileRepository,
    private val connector: SocketConnector,
    private val pushAllLimiter: PushAllLimiter,
) : ViewModel() {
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
                talkToPrinter()
            } catch (e: IOException) {
                // Disconnecting closes the socket, which also ends up here. That isn't a failure.
                currentCoroutineContext().ensureActive()
                note(if (e is MqttFailure) e.explain() else "The connection ended: ${e.message ?: e}")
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

    private suspend fun talkToPrinter() {
        val profile = profiles.get(profileId) ?: return note("This printer is no longer saved")
        val accessCode = when (val result = profiles.accessCode(profileId)) {
            is AccessCodeResult.Available -> result.code
            AccessCodeResult.MustReenter -> return note("Enter the access code again: the saved one can't be read")
        }

        withContext(Dispatchers.IO) {
            // TCP and TLS: open the pipe, and check that it leads to our printer.
            note("Connecting to ${profile.host}:${BambuProtocol.MQTT_PORT}")
            val socket = connector.connect(profile.host, BambuProtocol.MQTT_PORT, profile.serial)

            // Cancelling can't interrupt a waiting read, but closing the socket can.
            val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    socket.close()
                }
            }
            ensureActive()
            note("Certificate OK: this is ${profile.serial}")

            // MQTT: the whole conversation.
            val mqtt = BareMqtt(socket, log = ::log)
            if (mqtt.login(accessCode)) {
                setStatus(ConnectionStatus.Connected)
                mqtt.subscribe(profile.serial)
                if (pushAllLimiter.tryAcquire(profile.serial)) {
                    mqtt.askForStatus(profile.serial)
                } else {
                    note("Skipped the full status request: sent less than 5 minutes ago")
                }
                mqtt.listen()
            }
            closer.cancel()
        }
    }

    private fun setStatus(status: ConnectionStatus) = _state.update { it.withStatus(status) }

    private fun note(text: String) = log(TraceEntry(TraceEntry.Direction.Local, text))

    private fun log(entry: TraceEntry) = _state.update { it.withLogEntry(entry) }
}
