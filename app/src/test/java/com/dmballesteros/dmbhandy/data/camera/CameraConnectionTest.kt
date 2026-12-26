package com.dmballesteros.dmbhandy.data.camera

import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.MqttTarget
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val CODE = "s3cr3t99"

/** Runs the receiver against a fake camera on this computer, over a real but unencrypted socket. */
class CameraConnectionTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val trace = Collections.synchronizedList(mutableListOf<TraceEntry>())

    @After
    fun tearDown() = server.close()

    private class Camera(val input: DataInputStream, val output: OutputStream) {
        fun readLogin() = ByteArray(80).also(input::readFully)
        fun send(bytes: ByteArray) = output.run { write(bytes); flush() }
        fun waitForHangUp() = try {
            while (input.read() != -1) Unit
        } catch (_: IOException) {
            // Closed with bytes still on their way, which counts too.
        }
    }

    private fun camera(script: Camera.() -> Unit) = CompletableFuture<Unit>().also { result ->
        thread {
            try {
                server.accept().use { Camera(DataInputStream(it.getInputStream()), it.getOutputStream()).script() }
                result.complete(Unit)
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
    }

    private fun CompletableFuture<Unit>.check() {
        get(5, TimeUnit.SECONDS)
    }

    private fun jpeg(size: Int, fill: Int = 7) = ByteArray(size) { fill.toByte() }.also {
        it[0] = 0xFF.toByte()
        it[1] = 0xD8.toByte()
    }

    /** Written out by hand, so a mistake in the app's number order can't hide here too. */
    private fun header(size: Int) = ByteArray(16).also {
        it[0] = size.toByte()
        it[1] = (size shr 8).toByte()
        it[2] = (size shr 16).toByte()
        it[3] = (size shr 24).toByte()
        it[8] = 1
    }

    private fun framed(jpeg: ByteArray) = header(jpeg.size) + jpeg

    private fun pictures(silence: Int = 5_000) = cameraPictures(
        MqttTarget(server.inetAddress.hostAddress!!, server.localPort, "SERIAL", "bblp", CODE),
        { trace += it },
        { host, port, _ -> Socket(host, port) },
        silence,
    )

    private inline fun <reified T : MqttFailure> assertFails(pictures: Flow<ByteArray>): T = runBlocking {
        try {
            withTimeout(5_000) { pictures.collect {} }
        } catch (failure: MqttFailure) {
            if (failure is T) return@runBlocking failure
            throw failure
        }
        throw AssertionError("Expected ${T::class.simpleName}")
    }

    @Test
    fun `the login is exactly the documented 80 bytes`() {
        val expected = byteArrayOf(0x40, 0, 0, 0, 0, 0x30, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0) +
            "bblp".toByteArray() + ByteArray(28) + CODE.toByteArray() + ByteArray(24)
        assertArrayEquals(expected, cameraLogin("bblp", CODE))
    }

    @Test
    fun `logs in and receives a picture that arrives in pieces, then another`() = runBlocking<Unit> {
        val first = jpeg(70_000)
        val second = jpeg(300, fill = 9)
        val isFirstSeen = CompletableFuture<Unit>()
        val camera = camera {
            assertArrayEquals(cameraLogin("bblp", CODE), readLogin())
            framed(first).toList().chunked(9_000).forEach { send(it.toByteArray()); Thread.sleep(5) }
            isFirstSeen.check()
            send(framed(second))
            waitForHangUp()
        }
        val received = withTimeout(5_000) {
            val all = mutableListOf<ByteArray>()
            pictures().take(2).collect { all += it; isFirstSeen.complete(Unit) }
            all
        }
        camera.check()
        assertArrayEquals(first, received[0])
        assertArrayEquals(second, received[1])
    }

    @Test
    fun `a slow screen skips to the newest picture`() = runBlocking<Unit> {
        val isSent = CompletableFuture<Unit>()
        camera {
            readLogin()
            for (fill in 1..20) send(framed(jpeg(50, fill)))
            isSent.complete(Unit)
            waitForHangUp()
        }
        var last = 0
        var count = 0
        withTimeout(5_000) {
            pictures().first {
                count++
                last = it[2].toInt()
                if (count == 1) {
                    isSent.check()
                    Thread.sleep(200)
                }
                last == 20
            }
        }
        assertTrue("$count pictures shown", count < 20)
    }

    @Test
    fun `the access code never reaches the log`() = runBlocking<Unit> {
        camera { readLogin(); send(framed(jpeg(50))); waitForHangUp() }
        withTimeout(5_000) { pictures().first() }

        // The real code can only be in the login, whose log line comes from a masked packet.
        assertEquals(listOf("Camera login (code hidden)", "First picture: 50 bytes"), trace.map { it.description })
        val secretHex = CODE.toByteArray().joinToString(" ") { "%02x".format(it) }
        assertFalse(trace.any { CODE in it.description || secretHex in it.hex })
    }

    @Test
    fun `a wrong certificate stops before anything is sent`() {
        val target = MqttTarget("host", 1, "SERIAL", "bblp", CODE)
        val pictures = cameraPictures(target, { trace += it }, { _, _, _ -> throw MqttFailure.WrongPrinter("OTHER") })
        assertEquals("OTHER", assertFails<MqttFailure.WrongPrinter>(pictures).foundSerial)
        assertTrue(trace.isEmpty())
    }

    @Test
    fun `closing before the first picture and closing later are told apart`() {
        camera { readLogin() }
        assertFails<MqttFailure.ClosedDuringLogin>(pictures())

        camera { readLogin(); send(framed(jpeg(50))); send(header(500)) }
        assertFails<MqttFailure.ConnectionLost>(pictures())
    }

    @Test
    fun `silence ends the connection`() {
        camera { readLogin(); send(framed(jpeg(50))); waitForHangUp() }
        assertFails<MqttFailure.ConnectionLost>(pictures(silence = 200))
    }

    @Test
    fun `impossible sizes and data that isn't a JPEG are refused`() {
        for (bytes in listOf(header(-1), header(0), header(5 * 1024 * 1024), header(4) + byteArrayOf(1, 2, 3, 4))) {
            camera { readLogin(); send(bytes); waitForHangUp() }
            assertFails<MqttFailure.InvalidPacket>(pictures())
        }
    }

    @Test
    fun `stopping while busy hangs up and is never reported as a failure`() = runBlocking<Unit> {
        repeat(50) {
            val camera = camera {
                readLogin()
                try {
                    while (true) send(framed(jpeg(2_000)))
                } catch (_: IOException) {
                    // The app hung up.
                }
            }
            val isRunning = CompletableDeferred<Unit>()
            val ending = CompletableDeferred<Throwable>()
            val job = launch(Dispatchers.Default) {
                try {
                    pictures().collect { isRunning.complete(Unit) }
                } catch (e: Throwable) {
                    ending.complete(e)
                    throw e
                }
            }
            withTimeout(5_000) { isRunning.await(); job.cancelAndJoin() }

            camera.check()
            assertTrue("${ending.await()}", ending.await() is CancellationException)
        }
    }
}
