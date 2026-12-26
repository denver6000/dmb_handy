package com.dmballesteros.dmbhandy.data.mqtt

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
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
private val ACCEPTED = byteArrayOf(0x20, 2, 0, 0)

/** Runs the connection against a fake printer on this computer, over a real but unencrypted socket. */
class ConnectionTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val trace = Collections.synchronizedList(mutableListOf<TraceEntry>())

    @After
    fun tearDown() = server.close()

    private class Printer(val input: DataInputStream, val output: OutputStream) {
        fun read() = PacketCodec.read(input)
        fun send(bytes: ByteArray) = output.run { write(bytes); flush() }

        /** Returns when the app closes the connection. */
        fun waitForHangUp() = try {
            while (input.read() != -1) Unit
        } catch (_: IOException) {
            // Closed with bytes still on their way, which counts too.
        }
    }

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

    private fun packets(
        outgoing: Flow<ByteArray> = emptyFlow(),
        ping: Long = 60_000,
        silence: Int = 5_000,
        onTrace: (TraceEntry) -> Unit = { trace += it },
    ) = connection(
        MqttTarget(server.inetAddress.hostAddress!!, server.localPort, "SERIAL", "bblp", CODE),
        outgoing,
        onTrace,
        { host, port, _ -> Socket(host, port) },
        ping,
        silence,
    )

    private suspend fun Flow<IncomingPacket>.firstMessage() =
        withTimeout(5_000) { first { it is IncomingPacket.Publish } as IncomingPacket.Publish }

    private inline fun <reified T : MqttFailure> assertFails(packets: Flow<IncomingPacket>): T = runBlocking {
        try {
            withTimeout(5_000) { packets.collect {} }
        } catch (failure: MqttFailure) {
            if (failure is T) return@runBlocking failure
            throw failure
        }
        throw AssertionError("Expected ${T::class.simpleName}")
    }

    @Test
    fun `logs in, sends in order and receives a split report`() = runBlocking<Unit> {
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
            waitForHangUp()
        }

        val outgoing = flowOf(PacketCodec.subscribe("t"), PacketCodec.publish("cmd", "{}".toByteArray()))
        assertEquals(4_700, packets(outgoing).firstMessage().payload.size)

        printer.check()
        assertEquals(
            listOf(
                "Certificate OK: this is SERIAL", "CONNECT (code hidden)", "CONNACK: login accepted",
                "SUBSCRIBE", "SUBACK: subscribed", "PUBLISH", "PUBLISH: ${report.size} bytes",
            ).sorted(),
            trace.map { it.description }.sorted(),
        )
    }

    @Test
    fun `the first packet is the accepted login`() = runBlocking<Unit> {
        val printer = printer { read(); send(ACCEPTED); waitForHangUp() }
        assertEquals(IncomingPacket.ConnAck(0), withTimeout(5_000) { packets().first() })
        printer.check()
    }

    @Test
    fun `the access code never reaches the log`() = runBlocking<Unit> {
        printer { read(); send(ACCEPTED); waitForHangUp() }
        packets().first()

        val secretHex = CODE.toByteArray().joinToString(" ") { "%02x".format(it) }
        assertTrue(trace.any { "2a 2a" in it.hex }) // proves the hex reaches as far as the code
        assertFalse(trace.any { CODE in it.description || secretHex in it.hex })
    }

    @Test
    fun `a wrong certificate stops before anything is sent`() = runBlocking<Unit> {
        val target = MqttTarget("host", 1, "SERIAL", "bblp", CODE)
        val packets = connection(target, emptyFlow(), { trace += it }, { _, _, _ -> throw MqttFailure.WrongPrinter("OTHER") })
        assertEquals("OTHER", assertFails<MqttFailure.WrongPrinter>(packets).foundSerial)
        assertTrue(trace.isEmpty())
    }

    @Test
    fun `a refused login reports its code`() {
        printer { read(); send(byteArrayOf(0x20, 2, 0, 5)); waitForHangUp() }
        assertEquals(5, assertFails<MqttFailure.LoginRefused>(packets()).resultCode)
    }

    @Test
    fun `closing after CONNECT is its own failure`() {
        printer { read() }
        assertFails<MqttFailure.ClosedDuringLogin>(packets())
    }

    @Test
    fun `a refused subscription and a lost connection are told apart`() {
        printer { read(); send(ACCEPTED); send(byteArrayOf(0x90.toByte(), 3, 0, 1, 0x80.toByte())); waitForHangUp() }
        assertFails<MqttFailure.SubscriptionRefused>(packets())

        printer { read(); send(ACCEPTED) }
        assertFails<MqttFailure.ConnectionLost>(packets())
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
            waitForHangUp()
        }
        packets(ping = 100, silence = 400).firstMessage()
        printer.check()
    }

    @Test
    fun `unanswered pings end the connection`() {
        printer { read(); send(ACCEPTED); waitForHangUp() }
        assertFails<MqttFailure.ConnectionLost>(packets(ping = 50, silence = 300))
    }

    @Test
    fun `stopping right after the login is never reported as a failure`() = runBlocking<Unit> {
        val printer = printer { read(); send(ACCEPTED); waitForHangUp() }
        val ending = CompletableDeferred<Throwable?>()
        lateinit var job: Job
        job = launch(Dispatchers.Default, start = CoroutineStart.LAZY) {
            packets(onTrace = {
                if (it.direction == TraceEntry.Direction.Received) {
                    job.cancel()
                    Thread.sleep(200) // Long enough for the socket to be closed before it's used again
                }
            }).onCompletion { ending.complete(it) }.collect {}
        }
        withTimeout(5_000) { job.join() }

        printer.check()
        assertTrue("${ending.await()}", ending.await() is CancellationException)
    }

    @Test
    fun `stopping while busy hangs up and is never reported as a failure`() = runBlocking<Unit> {
        val nonStop = flow { while (true) { emit(PacketCodec.publish("cmd", ByteArray(100))); yield() } }
        repeat(50) {
            val printer = printer { read(); send(ACCEPTED); waitForHangUp() }
            val isConnected = CompletableDeferred<Unit>()
            val ending = CompletableDeferred<Throwable>()
            val job = launch(Dispatchers.Default) {
                try {
                    packets(nonStop).collect { isConnected.complete(Unit) }
                } catch (e: Throwable) {
                    ending.complete(e)
                    throw e
                }
            }
            withTimeout(5_000) { isConnected.await(); job.cancelAndJoin() }

            printer.check()
            assertTrue("${ending.await()}", ending.await() is CancellationException)
        }
    }
}
