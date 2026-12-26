package com.dmballesteros.dmbhandy.data.bare

import com.dmballesteros.dmbhandy.data.mqtt.PacketCodec
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val CODE = "s3cr3t99"
private val ACCEPTED = byteArrayOf(0x20, 2, 0, 0)

/** Talks to a fake printer on this computer and compares the bytes with the real client's codec. */
class BareMqttTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val trace = mutableListOf<TraceEntry>()

    @After
    fun tearDown() = server.close()

    private fun printer(script: (DataInputStream, OutputStream) -> Unit) = CompletableFuture<Unit>().also { result ->
        thread {
            try {
                server.accept().use { script(DataInputStream(it.getInputStream()), it.getOutputStream()) }
                result.complete(Unit)
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
    }

    private fun CompletableFuture<Unit>.check() {
        get(5, TimeUnit.SECONDS)
    }

    private fun connect(waitMillis: Int = 5_000) =
        BareMqtt(Socket(server.inetAddress, server.localPort), waitMillis) { trace += it }

    private fun DataInputStream.expect(packet: ByteArray) =
        assertArrayEquals(packet, ByteArray(packet.size).also(::readFully))

    @Test
    fun `sends the same bytes as the real client and reads a split report`() {
        val json = """{"print":{"x":"${"y".repeat(4_600)}"}}"""
        val printer = printer { input, output ->
            input.expect(PacketCodec.connect("dmbhandy-bare", "bblp", CODE, 60))
            output.write(ACCEPTED)
            input.expect(PacketCodec.subscribe("device/S1/report"))
            output.write(byteArrayOf(0x90.toByte(), 3, 0, 1, 0))
            val pushAll = """{"pushing":{"sequence_id":"1","command":"pushall"}}"""
            input.expect(PacketCodec.publish("device/S1/request", pushAll.toByteArray()))
            PacketCodec.publish("device/S1/report", json.toByteArray()).toList().chunked(1_000).forEach {
                output.write(it.toByteArray())
                Thread.sleep(20)
            }
        }

        val mqtt = connect()
        assertTrue(mqtt.login(CODE))
        mqtt.subscribe("S1")
        mqtt.askForStatus("S1")
        assertThrows(EOFException::class.java) { mqtt.listen() }
        printer.check()

        assertEquals("SUBACK: subscribed", trace[4].description)
        val report = trace[5].description
        assertTrue(report, report.startsWith("PUBLISH on device/S1/report, ${json.length} characters of JSON:\n{\"print\""))
    }

    @Test
    fun `the access code never reaches the log`() {
        printer { input, output -> PacketCodec.read(input); output.write(ACCEPTED) }
        connect().login(CODE)

        val secretHex = CODE.toByteArray().joinToString(" ") { "%02x".format(it) }
        assertTrue("2a 2a" in trace.first().hex)
        assertFalse(trace.any { CODE in it.description || secretHex in it.hex })
    }

    @Test
    fun `a refused login returns false`() {
        printer { input, output -> PacketCodec.read(input); output.write(byteArrayOf(0x20, 2, 0, 5)) }
        assertFalse(connect().login(CODE))
    }

    @Test
    fun `pings a quiet printer and one that never stops sending`() {
        val printer = printer { input, output ->
            PacketCodec.read(input)
            output.write(ACCEPTED)
            repeat(4) { // quiet, for longer than three waits in total
                assertEquals(0xC0, PacketCodec.read(input).firstByte)
                output.write(byteArrayOf(0xD0.toByte(), 0))
            }
            repeat(20) { // busy, with less than one wait between reports
                output.write(PacketCodec.publish("t", ByteArray(0)))
                Thread.sleep(20)
            }
            assertEquals(0xC0, PacketCodec.read(input).firstByte)
        }

        val mqtt = connect(waitMillis = 100)
        mqtt.login(CODE)
        assertThrows(IOException::class.java) { mqtt.listen() }
        printer.check()
    }

    @Test
    fun `gives up on a printer that never answers`() {
        val isDone = CompletableFuture<Unit>()
        printer { input, output -> PacketCodec.read(input); output.write(ACCEPTED); isDone.get(5, TimeUnit.SECONDS) }

        val mqtt = connect(waitMillis = 100)
        mqtt.login(CODE)
        val failure = assertThrows(IOException::class.java) { mqtt.listen() }
        isDone.complete(Unit)
        assertEquals("The printer stopped answering", failure.message)
    }
}
