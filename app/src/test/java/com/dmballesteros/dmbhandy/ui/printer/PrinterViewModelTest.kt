package com.dmballesteros.dmbhandy.ui.printer

import androidx.lifecycle.ViewModelStore
import com.dmballesteros.dmbhandy.data.camera.WatchCamera
import com.dmballesteros.dmbhandy.data.files.DownloadFailure
import com.dmballesteros.dmbhandy.data.files.DownloadFile
import com.dmballesteros.dmbhandy.data.mqtt.Connect
import com.dmballesteros.dmbhandy.data.mqtt.IncomingPacket
import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.PacketCodec
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.printer.PrintCommand
import com.dmballesteros.dmbhandy.data.printer.PrinterRepository
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.data.printer.PushAllLimiter
import com.dmballesteros.dmbhandy.data.printer.TempFiles
import com.dmballesteros.dmbhandy.data.profile.AccessCodeResult
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.data.profile.SaveResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flow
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
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val SERIAL = "01P00A000000000"

@OptIn(ExperimentalCoroutinesApi::class)
class PrinterViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val profiles = FakeProfiles()
    private val client = FakeConnection()
    private val camera = FakeCamera()
    private val files = FakeFiles()
    private val viewModel by lazy {
        val limiter = PushAllLimiter { dispatcher.scheduler.currentTime }
        PrinterViewModel(
            1L,
            profiles,
            PrinterRepository(profiles, client.connect, camera.watch, limiter, files.download, files.temp),
        )
    }
    private val status get() = viewModel.state.value.status
    private val problem get() = viewModel.state.value.problem
    private val printer get() = viewModel.state.value.printer
    private val log get() = viewModel.state.value.log.map { it.entry.description }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `connecting logs in, subscribes and asks for the full status`() {
        showPage()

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
        showPage()
        assertEquals(PrinterStatus(), printer)

        client.report("""{"print":{"nozzle_temper":210.0,"bed_temper":60.0,"mc_percent":42,"mc_remaining_time":95}}""")
        client.report("""{"print":{"bed_temper":61.0}}""")
        client.report("""{"info":{"command":"get_version"}}""")

        assertEquals(PrinterStatus(210.0, 61.0, 42, 95), printer)
    }

    @Test
    fun `losing the connection clears the values and connects again`() {
        showPage()
        client.report("""{"print":{"bed_temper":60.0}}""")
        advance(60_000)
        client.incoming.close(MqttFailure.ConnectionLost(IOException()))

        assertNull(printer)
        assertEquals(ConnectionStatus.Connecting, status)
        assertEquals("The connection was lost.", problem)

        advance(2_000)
        assertEquals(ConnectionStatus.Connected, status)
        assertEquals(PrinterStatus(), printer)
        assertNull(problem)
        assertTrue(log.toString(), log.last().endsWith("Asking again in 238 s"))

        fun requests() = client.calls.count { it.startsWith("publish") }
        advance(237_000)
        assertEquals(1, requests())
        advance(2_000)
        assertEquals(2, requests())
    }

    @Test
    fun `an unreachable printer is tried again, waiting longer each time`() {
        client.failure = MqttFailure.Unreachable(IOException())
        showPage()
        val attempts = listOf(2_000L, 5_000L, 10_000L, 30_000L, 30_000L).map { wait ->
            advance(wait - 1)
            val before = client.attempts
            advance(1)
            before to client.attempts
        }
        assertEquals(listOf(1 to 2, 2 to 3, 3 to 4, 4 to 5, 5 to 6), attempts)

        // A login that works starts the waits over.
        client.failure = null
        advance(30_000)
        assertEquals(ConnectionStatus.Connected, status)
        client.incoming.close(MqttFailure.ConnectionLost(IOException()))
        advance(2_000)
        assertEquals(ConnectionStatus.Connected, status)
    }

    @Test
    fun `hiding the page disconnects after 5 minutes and showing it connects again`() {
        val page = showPage()
        page.cancel()
        advance(299_000)
        assertTrue(client.isOpen)
        advance(2_000)
        assertFalse(client.isOpen)

        showPage()
        assertEquals(ConnectionStatus.Connected, status)
        assertEquals(PrinterStatus(), printer)
        assertEquals(2, client.calls.count { it.startsWith("publish") })
    }

    /** Presses Light, and keeps the answer once there is one. */
    private fun pressLight(isOn: Boolean): () -> Boolean? {
        var answer: Boolean? = null
        CoroutineScope(dispatcher).launch { answer = viewModel.switchLight(isOn) }
        return { answer }
    }

    private fun lightCommands() = client.calls.filter { "ledctrl" in it }

    @Test
    fun `the light is switched once the printer says so`() {
        showPage()
        client.report("""{"print":{"lights_report":[{"node":"chamber_light","mode":"off"}]}}""")
        val answer = pressLight(true)

        val expected = """publish device/$SERIAL/request {"system":{"sequence_id":"2","command":"ledctrl","led_node":"chamber_light","led_mode":"on",""" +
            """"led_on_time":500,"led_off_time":500,"loop_times":1,"interval_time":1000}}"""
        assertEquals(listOf(expected), lightCommands())
        advance(3_000)
        assertNull(answer())
        assertEquals(false, printer?.isLightOn)

        client.report("""{"print":{"lights_report":[{"node":"chamber_light","mode":"on"}]}}""")
        assertEquals(true, answer())
        assertEquals(true, printer?.isLightOn)
    }

    @Test
    fun `a printer that never switches its light is not believed`() {
        showPage()
        val answer = pressLight(true)
        advance(5_001)
        assertEquals(false, answer())
        assertEquals(1, lightCommands().size) // and not sent again
    }

    private fun give(command: PrintCommand): () -> Boolean? {
        var answer: Boolean? = null
        CoroutineScope(dispatcher).launch { answer = viewModel.control(command) }
        return { answer }
    }

    private fun printCommands() = client.calls.filter { """{"print":""" in it }

    private fun state(name: String) = client.report("""{"print":{"gcode_state":"$name"}}""")

    @Test
    fun `pause, resume and stop are done once the printer says so`() {
        showPage()
        state("RUNNING")
        for ((command, word, state) in listOf(
            Triple(PrintCommand.Pause, "pause", "PAUSE"), Triple(PrintCommand.Resume, "resume", "RUNNING"), Triple(PrintCommand.Stop, "stop", "FAILED"),
        )) {
            val answer = give(command)
            assertEquals("""publish device/$SERIAL/request {"print":{"sequence_id":"3","command":"$word","param":""}}""", printCommands().last())
            client.report("""{"print":{"nozzle_temper":210.0}}""")
            assertNull(answer())
            state(state)
            assertEquals(true, answer())
        }
        assertEquals(3, printCommands().size)
    }

    @Test
    fun `a stop that nobody answers has failed, and is not sent again`() {
        showPage()
        state("RUNNING")
        val answer = give(PrintCommand.Stop)
        advance(14_000)
        assertNull(answer())
        advance(1_001)
        assertEquals(false, answer())
        advance(600_000)
        assertEquals(1, printCommands().size)
    }

    @Test
    fun `losing the connection does not count as stopped, and a late stop is never sent`() {
        showPage()
        state("RUNNING")
        val answer = give(PrintCommand.Stop)
        client.incoming.close(MqttFailure.ConnectionLost(IOException()))
        assertNull(answer())
        assertEquals(false, give(PrintCommand.Stop)()) // while there is no connection
        advance(2_000)
        assertEquals(ConnectionStatus.Connected, status)
        assertNull(answer()) // connected again, but the state isn't known yet
        advance(14_000)
        assertEquals(false, answer())
        assertEquals(1, printCommands().size)
    }

    @Test
    fun `a light switched without a connection is not sent later`() {
        showPage()
        advance(60_000)
        client.incoming.close(MqttFailure.ConnectionLost(IOException()))
        assertEquals(false, pressLight(true)())
        advance(2_000)
        assertEquals(ConnectionStatus.Connected, status)
        assertEquals(emptyList<String>(), lightCommands())

        // The full status has to wait a few minutes now, but the light doesn't.
        pressLight(true)
        assertEquals(1, lightCommands().size)
    }

    @Test
    fun `removing a printer disconnects right away`() {
        showPage()
        assertTrue(client.isOpen)

        viewModel.forget()
        advance(1)

        assertFalse(client.isOpen)
        val before = client.attempts
        advance(600_000)
        assertEquals(before, client.attempts)
    }

    @Test
    fun `a problem says what to change`() {
        val kinds = listOf(
            MqttFailure.Unreachable(IOException()) to ProblemKind.Unreachable,
            MqttFailure.WrongPrinter("OTHER") to ProblemKind.WrongPrinter,
            MqttFailure.ClosedDuringLogin(IOException()) to ProblemKind.WrongCode,
        )
        for ((i, pair) in kinds.withIndex()) {
            client.failure = pair.first
            if (i == 0) showPage() else viewModel.retry()
            advance(1)
            assertEquals(pair.second, viewModel.state.value.problemKind)
        }
    }

    @Test
    fun `an unreadable code asks for it again without connecting`() {
        profiles.code = AccessCodeResult.MustReenter
        showPage()

        assertEquals(0, client.attempts)
        assertTrue(problem!!.startsWith("Enter the access code again"))
        assertEquals(ConnectionStatus.Disconnected, status)
    }

    @Test
    fun `a wrong printer or code is not retried until the user asks`() {
        for (failure in listOf(MqttFailure.WrongPrinter("OTHER"), MqttFailure.ClosedDuringLogin(IOException()))) {
            client.failure = failure
            client.attempts = 0
            val page = showPage()
            viewModel.retry()
            val attempts = client.attempts
            advance(120_000)

            assertEquals(attempts, client.attempts)
            assertEquals(failure.explain(), problem)
            assertEquals(ConnectionStatus.Disconnected, status)
            page.cancel()
        }

        client.failure = null
        showPage()
        viewModel.retry()
        assertEquals(ConnectionStatus.Connected, status)
        assertNull(problem)
    }

    @Test
    fun `leaving the page closes the connection`() {
        val store = ViewModelStore().apply { put("printer", viewModel) }
        showPage()
        assertTrue(client.isOpen)

        store.clear()
        assertFalse(client.isOpen)
    }

    /** Watches what the page watches. Cancel it to hide the page. */
    private fun showPage(withPrint: Boolean = false) = CoroutineScope(dispatcher).launch {
        launch { viewModel.state.collect {} }
        launch { viewModel.camera.collect {} }
        if (withPrint) launch { viewModel.print.collect {} }
    }

    private fun advance(millis: Long) = dispatcher.scheduler.run {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun `the camera runs only while connected and visible`() {
        val page = showPage()
        assertEquals("10.0.0.5:6000 $SERIAL bblp 12345678", camera.login)
        assertEquals(CameraState.Connecting, viewModel.camera.value)
        val jpeg = byteArrayOf(1)
        camera.pictures.trySend(jpeg)
        assertTrue((viewModel.camera.value as CameraState.Live).jpeg === jpeg)

        page.cancel()
        advance(4_000)
        assertTrue(camera.isOpen)
        advance(2_000)
        assertFalse(camera.isOpen)
        assertTrue(client.isOpen)

        showPage()
        assertTrue(camera.isOpen)
        client.incoming.close(MqttFailure.ConnectionLost(IOException()))
        assertFalse(camera.isOpen)
        assertEquals(CameraState.Off, viewModel.camera.value)
    }

    @Test
    fun `a model with a different camera still shows its status`() {
        profiles.serial = "00M00A000000000"
        showPage()

        assertEquals(ConnectionStatus.Connected, status)
        assertEquals(0, camera.opened)
        val failed = viewModel.camera.value as CameraState.Failed
        assertEquals("The X1C camera isn't supported yet.", failed.reason)
        assertFalse(failed.canRetry)
    }

    @Test
    fun `an unknown model still tries the camera`() {
        profiles.serial = "99Z00A000000000"
        showPage()

        assertEquals(1, camera.opened)
    }

    @Test
    fun `a camera failure leaves the status running`() {
        showPage()
        camera.pictures.trySend(byteArrayOf(1))
        camera.pictures.close(MqttFailure.ConnectionLost(IOException()))
        assertEquals(CameraState.Connecting, viewModel.camera.value) // the old picture is gone at once
        advance(2_000)
        assertEquals(2, camera.opened)

        // Without a picture in between, the next wait is longer.
        camera.pictures.close(MqttFailure.ConnectionLost(IOException()))
        advance(4_999)
        assertEquals(2, camera.opened)
        advance(1)
        assertEquals(3, camera.opened)

        camera.pictures.close(MqttFailure.InvalidPacket(IOException("bad")))
        advance(120_000)
        assertTrue(viewModel.camera.value is CameraState.Failed)
        assertEquals(3, camera.opened)
        assertEquals(ConnectionStatus.Connected, status)

        viewModel.retryCamera()
        assertEquals(4, camera.opened)
        assertEquals(CameraState.Connecting, viewModel.camera.value)
    }

    @Test
    fun `the log keeps the last 200 lines`() {
        client.linesToLog = 300
        showPage()

        val lines = viewModel.state.value.log
        assertEquals(200, lines.size)
        assertEquals(200, lines.map { it.id }.distinct().size)
    }

    private val print get() = viewModel.print.value
    private fun running(name: String = "Boat") =
        """{"print":{"gcode_state":"RUNNING","gcode_file":"$name.gcode.3mf","subtask_name":"$name","layer_num":1}}"""

    /** The download runs on real threads, so let those finish instead of moving the test's clock. */
    private fun waitForPrint(isDone: () -> Boolean) {
        val stopAt = System.nanoTime() + 5_000_000_000
        while (!isDone()) {
            assertTrue("still $print", System.nanoTime() < stopAt)
            Thread.sleep(5)
            dispatcher.scheduler.runCurrent()
        }
    }

    @Test
    fun `the shape of a print is loaded once, even when the connection drops`() {
        showPage(withPrint = true)
        assertTrue(print is PrintViewState.None)
        client.report("""{"print":{"gcode_state":"PREPARE","gcode_file":"Boat.gcode.3mf"}}""")
        assertEquals(emptyList<String>(), files.downloads)

        client.report(running())
        waitForPrint { print is PrintViewState.Ready }
        assertEquals(10 * 3, (print as PrintViewState.Ready).mesh.indices.size)
        assertEquals(listOf("10.0.0.5:990 $SERIAL /Boat.gcode.3mf"), files.downloads)
        assertEquals(0, files.leftOver)

        client.incoming.close(MqttFailure.ConnectionLost(IOException()))
        advance(2_000)
        assertTrue(print is PrintViewState.Ready)
        client.report(running())
        assertEquals(1, files.downloads.size)

        client.report("""{"print":{"gcode_state":"FINISH"}}""")
        assertTrue(print is PrintViewState.None)
        client.report(running("Vase"))
        waitForPrint { print is PrintViewState.Ready }
        assertEquals(2, files.downloads.size)
    }

    @Test
    fun `a failed download is only repeated on request`() {
        files.failure = DownloadFailure.NotFound()
        showPage(withPrint = true)
        client.report(running())
        waitForPrint { print is PrintViewState.Failed }
        assertEquals("The G-code of this print isn't on the printer's SD card.", (print as PrintViewState.Failed).reason)
        advance(600_000)
        assertEquals(1, files.downloads.size)
        assertEquals(ConnectionStatus.Connected, status) // the rest keeps working

        files.failure = null
        viewModel.retryPrint()
        waitForPrint { print is PrintViewState.Ready }
        assertEquals(0, files.leftOver)
    }
}

/** Answers a download with a small print, or with [failure]. */
private class FakeFiles {
    val downloads = mutableListOf<String>()
    var failure: IOException? = null
    private val made = mutableListOf<File>()
    val leftOver get() = made.count { it.exists() }

    val temp = TempFiles { File.createTempFile("print", ".3mf").also { made += it } }
    val download = DownloadFile { target, paths, into, _ ->
        flow {
            downloads += "${target.host}:${target.port} ${target.serial} ${paths.first()}"
            failure?.let { throw it }
            ZipOutputStream(into.outputStream()).use {
                it.putNextEntry(ZipEntry("Metadata/plate_1.gcode"))
                it.write(SMALL_PRINT.toByteArray())
            }
            emit(into.length())
        }
    }
}

private val SMALL_PRINT = """
    M83
    ; CHANGE_LAYER
    ; Z_HEIGHT: 0.2
    ; LAYER_HEIGHT: 0.2
    ; FEATURE: Outer wall
    G1 X0 Y0
    G1 X9 Y0 E1
    G1 X9 Y9 E1
    G1 X0 Y9 E1
    G1 X0 Y0 E1
""".trimIndent()

private class FakeCamera {
    var opened = 0
    var isOpen = false
    var login = ""
    var pictures = Channel<ByteArray>(Channel.UNLIMITED)

    val watch = WatchCamera { target, _ ->
        flow {
            opened++
            login = "${target.host}:${target.port} ${target.serial} ${target.username} ${target.password}"
            pictures = Channel(Channel.UNLIMITED)
            isOpen = true
            try {
                for (picture in pictures) emit(picture)
            } finally {
                isOpen = false
            }
        }
    }
}

private class FakeConnection {
    val calls = mutableListOf<String>()
    var failure: MqttFailure? = null
    var isOpen = false
    var linesToLog = 1
    var attempts = 0
    var incoming = Channel<IncomingPacket.Publish>(Channel.UNLIMITED)

    fun report(json: String) {
        incoming.trySend(IncomingPacket.Publish("device/$SERIAL/report", json.toByteArray())).getOrThrow()
    }

    val connect = Connect { target, outgoing, onTrace ->
        channelFlow {
            attempts++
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
    var serial = SERIAL
    private val saved get() = PrinterProfile(1, "Garage", "10.0.0.5", serial)

    override val profiles get() = flowOf(listOf(saved))
    override suspend fun get(id: Long) = saved.takeIf { it.id == id }
    override suspend fun accessCode(id: Long) = code
    override suspend fun add(name: String, host: String, serial: String, accessCode: String) = SaveResult.Saved
    override suspend fun update(profile: PrinterProfile, newAccessCode: String?) = SaveResult.Saved
    override suspend fun delete(id: Long) = Unit
}
