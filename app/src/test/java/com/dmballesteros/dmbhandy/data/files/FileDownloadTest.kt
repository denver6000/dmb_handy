package com.dmballesteros.dmbhandy.data.files

import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.MqttTarget
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val CODE = "s3cr3t99"

/** Downloads from a fake printer on this computer, over real but unencrypted sockets. */
class FileDownloadTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val address = InetAddress.getLoopbackAddress()
    private val server = ServerSocket(0, 1, address)
    private val dataServer = ServerSocket(0, 5, address)
    private val trace = Collections.synchronizedList(mutableListOf<TraceEntry>())
    private val commands = Collections.synchronizedList(mutableListOf<String>())
    private val sessionPorts = Collections.synchronizedList(mutableListOf<Int>())
    private val content = ByteArray(300_000) { (it * 7).toByte() }
    private val into by lazy { folder.newFile() }

    private var files = mapOf("/Benchy.gcode.3mf" to content)
    private var ending = "226 Transfer complete"
    private var passwordAnswer = "230 Login successful"
    private var isSilent = false
    private val hungUp = CompletableFuture<Unit>()

    private val sockets = object : FileSockets {
        override fun open(host: String, port: Int) = Socket(host, port)
        override fun secure(raw: Socket, host: String, sessionPort: Int, serial: String): Socket {
            sessionPorts += sessionPort
            return raw
        }
    }

    @After
    fun tearDown() {
        server.close()
        dataServer.close()
    }

    private fun startPrinter() = thread {
        try {
            server.accept().use { socket ->
                val input = socket.getInputStream().bufferedReader()
                fun answer(text: String) = socket.getOutputStream().write("$text\r\n".toByteArray())
                answer("220-Welcome\r\n to the printer\r\n220 Ready")
                while (true) {
                    val command = input.readLine() ?: break
                    commands += command
                    when (command.substringBefore(' ')) {
                        "USER" -> answer("331 Please specify the password.")
                        "PASS" -> answer(passwordAnswer)
                        "PASV" -> dataServer.localPort.let { answer("227 Entering Passive Mode (9,9,9,9,${it / 256},${it % 256}).") }
                        "RETR" -> {
                            val file = files[command.substringAfter(' ')]
                            val data = dataServer.accept()
                            if (file == null) {
                                answer("550 Failed to open file.")
                            } else {
                                answer("150 Opening BINARY mode data connection (${file.size} bytes).")
                                data.getOutputStream().write(file)
                                if (isSilent) data.getInputStream().read()
                                data.close()
                                answer(ending)
                            }
                        }
                        else -> answer("200 OK")
                    }
                }
            }
        } catch (_: IOException) {
            // The app hung up.
        }
        hungUp.complete(Unit)
    }

    private fun download(vararg paths: String) = downloadFile(
        MqttTarget(address.hostAddress!!, server.localPort, "SERIAL", "bblp", CODE), paths.toList(), into, { trace += it }, sockets,
    )

    private fun run(vararg paths: String) = runBlocking { withTimeout(5_000) { download(*paths).toList() } }

    private inline fun <reified T : IOException> assertFails(vararg paths: String) = try {
        run(*paths)
        fail("Should have failed")
    } catch (e: IOException) {
        assertTrue("$e", e is T)
    }

    @Test
    fun `the whole file arrives`() {
        startPrinter()
        assertEquals(content.size.toLong(), run("/Benchy.gcode.3mf").last())
        assertArrayEquals(content, into.readBytes())
        assertEquals(
            listOf("USER bblp", "PASS $CODE", "PBSZ 0", "PROT P", "TYPE I", "PASV", "RETR /Benchy.gcode.3mf"),
            commands,
        )
        // Both connections continue the same TLS session
        assertEquals(listOf(server.localPort, server.localPort), sessionPorts)
        hungUp.get(5, TimeUnit.SECONDS)
    }

    @Test
    fun `other places are tried when the file isn't in the first`() {
        files = mapOf("/cache/Benchy.gcode.3mf" to content)
        startPrinter()
        run("/Benchy.gcode.3mf", "/cache/Benchy.gcode.3mf", "/never.3mf")
        assertArrayEquals(content, into.readBytes())
        assertFalse("RETR /never.3mf" in commands)
    }

    @Test
    fun `a missing file is reported`() {
        startPrinter()
        assertFails<DownloadFailure.NotFound>("/a.3mf", "/b.3mf")
    }

    @Test
    fun `a file that was cut off isn't accepted`() {
        ending = "426 Failure writing network stream."
        startPrinter()
        assertFails<DownloadFailure.Refused>("/Benchy.gcode.3mf")
    }

    @Test
    fun `a wrong code is reported and never shown in the log`() {
        passwordAnswer = "530 Login incorrect."
        startPrinter()
        assertFails<MqttFailure.ClosedDuringLogin>("/Benchy.gcode.3mf")
        assertTrue(trace.any { "PASS ********" in it.description })
        assertFalse(trace.any { CODE in it.description || CODE in it.hex })
    }

    @Test
    fun `a file name can't add its own commands`() {
        startPrinter()
        assertFails<DownloadFailure.Refused>("/a\r\nDELE /b")
        assertFalse(commands.any { "DELE" in it || "RETR" in it })
    }

    @Test
    fun `stopping halfway hangs up and isn't a failure`() = runBlocking<Unit> {
        isSilent = true
        startPrinter()
        val started = CompletableDeferred<Unit>()
        var problem: Throwable? = null
        val job = launch(Dispatchers.Default) {
            try {
                download("/Benchy.gcode.3mf").collect { started.complete(Unit) }
            } catch (e: IOException) {
                problem = e
            }
        }
        withTimeout(5_000) { started.await(); job.cancelAndJoin() }
        hungUp.get(5, TimeUnit.SECONDS)
        assertEquals(null, problem)
    }

    @Test
    fun `losing the connection is reported`() {
        thread { server.accept().close() }
        assertFails<MqttFailure.ConnectionLost>("/Benchy.gcode.3mf")
    }
}
