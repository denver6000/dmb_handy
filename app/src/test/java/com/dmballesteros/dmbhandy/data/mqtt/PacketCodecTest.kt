package com.dmballesteros.dmbhandy.data.mqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters
import java.io.DataInputStream
import java.io.EOFException
import java.net.ProtocolException

private fun bytes(hex: String) = hex.split(" ").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()
private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it) }
private fun input(hex: String) = DataInputStream(bytes(hex).inputStream())
private fun decode(hex: String) = PacketCodec.decode(PacketCodec.read(input(hex)))

class PacketCodecTest {
    private val lengths = mapOf("00" to 0, "7f" to 127, "80 01" to 128, "90 4e" to 10_000, "ff ff ff 7f" to 268_435_455)

    @Test
    fun `lengths are read and written`() = lengths.forEach { (hex, length) ->
        val source = input(hex)
        assertEquals(length, PacketCodec.readLength(source))
        assertEquals("$hex was not read to the end", 0, source.available())
        assertEquals(hex, PacketCodec.encodeLength(length).hex())
    }

    @Test
    fun `a length longer than 4 bytes is rejected`() {
        assertThrows(ProtocolException::class.java) { PacketCodec.readLength(input("80 80 80 80 01")) }
    }

    @Test
    fun `outgoing packets have the exact bytes MQTT expects`() {
        assertEquals(
            "10 13 00 04 4d 51 54 54 04 c2 00 3c 00 01 61 00 01 62 00 01 63",
            PacketCodec.connect("a", "b", "c", keepAliveSeconds = 60).hex(),
        )
        assertEquals("82 08 00 01 00 03 61 2f 62 00", PacketCodec.subscribe("a/b").hex())
        assertEquals("30 07 00 03 61 2f 62 7b 7d", PacketCodec.publish("a/b", "{}".toByteArray()).hex())
        assertEquals("c0 00", PacketCodec.pingRequest().hex())
        assertEquals("e0 00", PacketCodec.disconnect().hex())
    }

    @Test
    fun `answers are decoded`() {
        assertEquals(IncomingPacket.ConnAck(0), decode("20 02 00 00"))
        assertEquals(IncomingPacket.ConnAck(5), decode("20 02 00 05"))
        assertEquals(IncomingPacket.SubAck(true), decode("90 03 00 01 00"))
        assertEquals(IncomingPacket.SubAck(false), decode("90 03 00 01 80"))
        assertEquals(IncomingPacket.PingResp, decode("d0 00"))
        assertEquals(IncomingPacket.Unknown(15), decode("f0 00"))
    }

    @Test
    fun `broken packets are rejected`() {
        assertThrows(ProtocolException::class.java) { decode("20 01 00") }
        assertThrows(ProtocolException::class.java) { decode("90 02 00 01") }
        assertThrows(EOFException::class.java) { decode("20 02 00") }
        // Claims 256 MB. This must fail before the memory is reserved.
        assertThrows(ProtocolException::class.java) { decode("30 ff ff ff 7f") }
    }
}

/** Splitting a PUBLISH body into its topic and payload, one step at a time. */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DecodePublishTest {
    // 00 03 = the topic has 3 letters, 61 2f 62 = "a/b", 7b 7d = "{}"
    private val example = bytes("00 03 61 2f 62 7b 7d")

    @Test
    fun `1 the topic is read`() =
        assertEquals("topic", "a/b", PacketCodec.decodePublish(example).topic)

    @Test
    fun `2 the payload is everything after the topic`() =
        assertEquals("payload", "{}", String(PacketCodec.decodePublish(example).payload))

    @Test
    fun `3 an empty payload is allowed`() {
        val message = PacketCodec.decodePublish(bytes("00 03 61 2f 62"))
        assertEquals("topic", "a/b", message.topic)
        assertEquals("payload size", 0, message.payload.size)
    }

    @Test
    fun `4 long topics are read, which needs both length bytes and unsigned bytes`() {
        for ((lengthBytes, length) in listOf("00 c8" to 200, "01 2c" to 300)) {
            val topic = "t".repeat(length)
            val body = bytes(lengthBytes) + topic.toByteArray() + bytes("01")
            assertEquals("topic", topic, PacketCodec.decodePublish(body).topic)
        }
    }

    @Test
    fun `5 a body that is too short is rejected with requireBody`() {
        for (hex in listOf("", "00", "00 05 61")) {
            assertThrows(ProtocolException::class.java) { PacketCodec.decodePublish(bytes(hex)) }
        }
    }
}
