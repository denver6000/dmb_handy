package com.dmballesteros.dmbhandy.data.mqtt

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val CODE = "s3cr3t99"
private val ACCEPTED = byteArrayOf(0x20, 2, 0, 0)

/** Runs the client against a fake printer on this computer, over a real but unencrypted socket. */
class SocketMqttClientTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val trace = Collections.synchronizedList(mutableListOf<TraceEntry>())

    @After
    fun tearDown() = server.close()

    private class Printer(val input: DataInputStream, val output: OutputStream) {
        fun read() = PacketCodec.read(input)
        fun send(bytes: ByteArray) = output.run { write(bytes); flush() }
    }

    /** Runs [script] as the printer. The result carries any failed check back to the test. */
    private fun printer(script: Printer.() -> Unit) = CompletableFuture<Unit>().also { result ->
        thread {
            try {
                server.accept().use { Printer(DataInputStream(it.getInputStream()), it.getOutputStream()).script() }
                result.complete(Unit)
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
    }

    private fun CompletableFuture<Unit>.check() {
        get(5, TimeUnit.SECONDS)
    }

    private fun client(ping: Long = 60_000, silence: Int = 5_000) =
        SocketMqttClient({ host, port, _ -> Socket(host, port) }, ping, silence)

    private suspend fun SocketMqttClient.connect(block: suspend MqttSession.() -> Unit) = withTimeout(5_000) {
        val target = MqttTarget(server.inetAddress.hostAddress!!, server.localPort, "SERIAL", "bblp", CODE)
        connect(target, { trace += it }, block)
    }

    private inline fun <reified T : MqttFailure> assertFails(noinline block: suspend () -> Unit): T = runBlocking {
        try {
            block()
        } catch (failure: MqttFailure) {
            if (failure is T) return@runBlocking failure
            throw failure
        }
        fail("Expected ${T::class.simpleName}")
        error("unreachable")
    }

    @Test
    fun `logs in, subscribes, publishes, receives a split report and says goodbye`() = runBlocking<Unit> {
        val report = PacketCodec.publish("t", ByteArray(4_700) { 'x'.code.toByte() })
        val printer = printer {
            val login = read()
            assertEquals(0x10, login.firstByte)
            assertTrue(String(login.body).endsWith(CODE))
            send(ACCEPTED)
            assertEquals(0x82, read().firstByte)
            send(byteArrayOf(0x90.toByte(), 3, 0, 1, 0))
            assertEquals(0x30, read().firstByte)
            report.toList().chunked(1_000).forEach { send(it.toByteArray()); Thread.sleep(20) }
            assertEquals(0xE0, read().firstByte)
        }

        client().connect {
            subscribe("t")
            publish("cmd", "{}".toByteArray())
            messages.first()
        }

        printer.check()
        assertEquals(
            listOf(
                "Certificate OK: this is SERIAL", "CONNECT (code hidden)", "CONNACK: login accepted",
                "SUBSCRIBE t", "SUBACK: subscribed", "PUBLISH cmd", "PUBLISH: ${report.size} bytes",
            ).sorted(),
            trace.map { it.description }.sorted(),
        )
    }

    @Test
    fun `the access code never reaches the log`() = runBlocking<Unit> {
        val printer = printer { read(); send(ACCEPTED); read() }
        client().connect { }
        printer.check()

        val secretHex = CODE.toByteArray().joinToString(" ") { "%02x".format(it) }
        val maskHex = "2a 2a"
        assertTrue(trace.any { maskHex in it.hex }) // proves the hex reaches as far as the code
        assertFalse(trace.any { CODE in it.description || secretHex in it.hex })
    }

    @Test
    fun `a refused login reports its code`() {
        printer { read(); send(byteArrayOf(0x20, 2, 0, 5)); read() }
        assertEquals(5, assertFails<MqttFailure.LoginRefused> { client().connect { } }.resultCode)
    }

    @Test
    fun `closing after CONNECT is its own failure`() {
        printer { read() }
        assertFails<MqttFailure.ClosedDuringLogin> { client().connect { } }
    }

    @Test
    fun `a refused subscription and a lost connection are told apart`() {
        printer { read(); send(ACCEPTED); send(byteArrayOf(0x90.toByte(), 3, 0, 1, 0x80.toByte())); read() }
        assertFails<MqttFailure.SubscriptionRefused> { client().connect { messages.collect {} } }

        printer { read(); send(ACCEPTED) }
        assertFails<MqttFailure.ConnectionLost> { client().connect { messages.collect {} } }
    }

    @Test
    fun `pings keep a quiet connection alive`() = runBlocking<Unit> {
        val printer = printer {
            read()
            send(ACCEPTED)
            // Quiet for longer than the silence limit, except for the ping answers.
            repeat(6) {
                assertEquals(0xC0, read().firstByte)
                send(byteArrayOf(0xD0.toByte(), 0))
            }
            send(PacketCodec.publish("t", ByteArray(0)))
            // Pings may still arrive before the goodbye.
            while (read().firstByte != 0xE0) Unit
        }
        client(ping = 100, silence = 400).connect { messages.first() }
        printer.check()
    }

    @Test
    fun `unanswered pings end the connection`() {
        printer { read(); send(ACCEPTED); while (true) read() }
        assertFails<MqttFailure.ConnectionLost> { client(ping = 50, silence = 300).connect { messages.collect {} } }
    }

    @Test
    fun `cancelling interrupts a waiting read and says goodbye`() = runBlocking<Unit> {
        val printer = printer { read(); send(ACCEPTED); assertEquals(0xE0, read().firstByte) }
        val isConnected = CompletableDeferred<Unit>()
        val job = launch { client().connect { isConnected.complete(Unit); messages.collect {} } }

        isConnected.await()
        withTimeout(2_000) { job.cancelAndJoin() }
        printer.check()
    }
}
