package com.dmballesteros.dmbhandy.ui.printer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.dmballesteros.dmbhandy.data.mqtt.Connect
import com.dmballesteros.dmbhandy.data.mqtt.IncomingPacket
import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.PacketCodec
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.printer.PrinterRepository
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.data.printer.PushAllLimiter
import com.dmballesteros.dmbhandy.data.profile.AccessCodeResult
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.data.profile.SaveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException

private const val SERIAL = "01P00A000000000"

@OptIn(ExperimentalCoroutinesApi::class)
class PrinterViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val profiles = FakeProfiles()
    private val client = FakeConnection()
    private val viewModel by lazy {
        val limiter = PushAllLimiter { dispatcher.scheduler.currentTime }
        PrinterViewModel(
            SavedStateHandle(mapOf("profileId" to 1L)),
            profiles,
            PrinterRepository(profiles, client.connect, limiter),
        )
    }
    private val status get() = viewModel.state.value.status
    private val printer get() = viewModel.state.value.printer
    private val log get() = viewModel.state.value.log.map { it.entry.description }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `connecting logs in, subscribes and asks for the full status`() {
        viewModel.connect()

        assertEquals("Garage", viewModel.state.value.name)
        assertEquals(ConnectionStatus.Connected, status)
        assertEquals(
            listOf(
                "login 10.0.0.5:8883 $SERIAL bblp 12345678",
                "subscribe device/$SERIAL/report",
                """publish device/$SERIAL/request {"pushing":{"sequence_id":"1","command":"pushall"}}""",
            ),
            client.calls,
        )
        assertEquals(listOf("Connecting to 10.0.0.5:8883", "from client"), log)
    }

    @Test
    fun `updates are merged into what is already known`() {
        viewModel.connect()
        assertEquals(PrinterStatus(), printer)

        client.report("""{"print":{"nozzle_temper":210.0,"bed_temper":60.0,"mc_percent":42,"mc_remaining_time":95}}""")
        client.report("""{"print":{"bed_temper":61.0}}""")
        client.report("""{"info":{"command":"get_version"}}""")

        assertEquals(PrinterStatus(210.0, 61.0, 42, 95), printer)
    }

    @Test
    fun `losing the connection clears the values`() {
        viewModel.connect()
        client.report("""{"print":{"bed_temper":60.0}}""")
        client.incoming.close(MqttFailure.ConnectionLost(IOException()))

        assertNull(printer)
        assertEquals(ConnectionStatus.Disconnected, status)
        assertTrue("The connection was lost." in log)
    }

    @Test
    fun `reconnecting starts empty and asks for the full status once 5 minutes have passed`() {
        viewModel.connect()
        client.report("""{"print":{"bed_temper":60.0}}""")
        dispatcher.scheduler.advanceTimeBy(60_000)
        viewModel.disconnect()
        assertNull(printer)
        assertEquals(ConnectionStatus.Disconnected, status)

        viewModel.connect()
        assertEquals(PrinterStatus(), printer)
        assertTrue(log.toString(), log.last().endsWith("Asking again in 240 s"))
        fun requests() = client.calls.count { it.startsWith("publish") }

        dispatcher.scheduler.advanceTimeBy(239_000)
        assertEquals(1, requests())
        dispatcher.scheduler.advanceTimeBy(2_000)
        assertEquals(2, requests())
    }

    @Test
    fun `an unreadable code asks for it again without connecting`() {
        profiles.code = AccessCodeResult.MustReenter
        viewModel.connect()

        assertTrue(client.calls.isEmpty())
        assertTrue(log.first().startsWith("Enter the access code again"))
        assertEquals(ConnectionStatus.Disconnected, status)
    }

    @Test
    fun `a failure is explained and connecting can be tried again`() {
        client.failure = MqttFailure.WrongPrinter("OTHER")
        viewModel.connect()

        assertTrue(log.any { "that printer is OTHER" in it })
        assertEquals(ConnectionStatus.Disconnected, status)

        client.failure = null
        viewModel.connect()
        assertEquals(ConnectionStatus.Connected, status)
    }

    @Test
    fun `leaving the page closes the connection`() {
        val store = ViewModelStore().apply { put("printer", viewModel) }
        viewModel.connect()
        assertTrue(client.isOpen)

        store.clear()
        assertFalse(client.isOpen)
    }

    @Test
    fun `the log keeps the last 200 lines`() {
        client.linesToLog = 300
        viewModel.connect()

        val lines = viewModel.state.value.log
        assertEquals(200, lines.size)
        assertEquals(200, lines.map { it.id }.distinct().size)
    }
}

private class FakeConnection {
    val calls = mutableListOf<String>()
    var failure: MqttFailure? = null
    var isOpen = false
    var linesToLog = 1
    var incoming = Channel<IncomingPacket.Publish>(Channel.UNLIMITED)

    fun report(json: String) {
        incoming.trySend(IncomingPacket.Publish("device/$SERIAL/report", json.toByteArray())).getOrThrow()
    }

    val connect = Connect { target, outgoing, onTrace ->
        channelFlow {
            failure?.let { throw it }
            calls += "login ${target.host}:${target.port} ${target.serial} ${target.username} ${target.password}"
            repeat(linesToLog) { onTrace(TraceEntry(TraceEntry.Direction.Local, "from client")) }
            incoming = Channel(Channel.UNLIMITED)
            isOpen = true
            try {
                send(IncomingPacket.ConnAck(0))
                launch { outgoing.collect { calls += describe(it) } }
                for (packet in incoming) send(packet)
            } finally {
                isOpen = false
            }
        }
    }

    private fun describe(bytes: ByteArray): String {
        val packet = PacketCodec.read(DataInputStream(bytes.inputStream()))
        if (packet.firstByte == 0x82) return "subscribe ${String(packet.body.copyOfRange(4, packet.body.size - 1))}"
        val message = PacketCodec.decodePublish(packet.body)
        return "publish ${message.topic} ${String(message.payload)}"
    }
}

internal class FakeProfiles : PrinterProfileRepository {
    var code: AccessCodeResult = AccessCodeResult.Available("12345678")
    private val saved = PrinterProfile(1, "Garage", "10.0.0.5", SERIAL)

    override val profiles = flowOf(listOf(saved))
    override suspend fun get(id: Long) = saved.takeIf { it.id == id }
    override suspend fun accessCode(id: Long) = code
    override suspend fun add(name: String, host: String, serial: String, accessCode: String) = SaveResult.Saved
    override suspend fun update(profile: PrinterProfile, newAccessCode: String?) = SaveResult.Saved
    override suspend fun delete(id: Long) = Unit
}
