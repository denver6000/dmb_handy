package com.dmballesteros.dmbhandy.ui.printer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.PacketCodec
import com.dmballesteros.dmbhandy.data.mqtt.SocketConnector
import com.dmballesteros.dmbhandy.data.printer.PushAllLimiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@OptIn(ExperimentalCoroutinesApi::class)
class BareMqttViewModelTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val hangUp = CompletableFuture<Unit>()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        server.close()
    }

    private fun viewModel(connector: SocketConnector) =
        BareMqttViewModel(SavedStateHandle(mapOf("profileId" to 1L)), FakeProfiles(), connector, PushAllLimiter { 0 })

    /** Accepts one login, then reads until the app hangs up. */
    private fun startPrinter() = thread {
        server.accept().use {
            PacketCodec.read(DataInputStream(it.getInputStream()))
            it.getOutputStream().write(byteArrayOf(0x20, 2, 0, 0))
            while (it.getInputStream().read() != -1) Unit
            hangUp.complete(Unit)
        }
    }

    private fun BareMqttViewModel.waitFor(status: ConnectionStatus) = runBlocking {
        withTimeout(5_000) { state.first { it.status == status } }
    }

    @Test
    fun `disconnecting hangs up without showing a failure`() {
        startPrinter()
        val viewModel = viewModel { _, _, _ -> Socket(server.inetAddress, server.localPort) }

        viewModel.connect()
        viewModel.waitFor(ConnectionStatus.Connected)
        viewModel.disconnect()
        val log = viewModel.waitFor(ConnectionStatus.Disconnected).log.map { it.entry.description }

        hangUp.get(5, TimeUnit.SECONDS)
        assertEquals("Disconnected", log.last())
        assertTrue(log.toString(), log.none { "connection ended" in it })
    }

    @Test
    fun `leaving the page hangs up`() {
        startPrinter()
        val viewModel = viewModel { _, _, _ -> Socket(server.inetAddress, server.localPort) }
        val store = ViewModelStore().apply { put("printer", viewModel) }

        viewModel.connect()
        viewModel.waitFor(ConnectionStatus.Connected)
        store.clear()

        hangUp.get(5, TimeUnit.SECONDS)
    }

    @Test
    fun `the wrong printer is explained`() {
        val viewModel = viewModel { _, _, _ -> throw MqttFailure.WrongPrinter("OTHER") }

        viewModel.connect()
        val log = viewModel.waitFor(ConnectionStatus.Disconnected).log.map { it.entry.description }

        assertTrue(log.toString(), log.any { "that printer is OTHER" in it })
    }
}
