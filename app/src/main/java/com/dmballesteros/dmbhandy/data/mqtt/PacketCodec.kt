package com.dmballesteros.dmbhandy.data.mqtt

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.ProtocolException

/** A packet split at its length field, before we look at what the body means. */
class RawPacket(val firstByte: Int, val body: ByteArray)

/**
 * Turns MQTT 3.1.1 packets into bytes and back. Every packet has the same shape:
 *
 *     [type and flags: 1 byte][length of the body: 1-4 bytes][body]
 */
object PacketCodec {
    private const val PROTOCOL_LEVEL = 4 // MQTT 3.1.1
    private const val CONNECT_FLAGS = 0xC2 // username + password + clean session
    private const val PACKET_ID = 1 // we have one subscription, so its ID never needs to change
    private const val SUBSCRIPTION_REFUSED = 0x80

    /** The length field allows 256 MB. A full P1S report is about 5 KB. */
    private const val MAX_BODY_BYTES = 1024 * 1024

    // --- Building ---

    fun connect(clientId: String, username: String, password: String, keepAliveSeconds: Int) = packet(
        0x10,
        mqttString("MQTT") + bytes(PROTOCOL_LEVEL, CONNECT_FLAGS) + twoBytes(keepAliveSeconds) +
            mqttString(clientId) + mqttString(username) + mqttString(password),
    )

    /** Asks for QoS 0: each message is sent once, without confirmation. */
    fun subscribe(topic: String) = packet(0x82, twoBytes(PACKET_ID) + mqttString(topic) + bytes(0))

    fun publish(topic: String, payload: ByteArray) = packet(0x30, mqttString(topic) + payload)

    fun pingRequest() = packet(0xC0)

    fun disconnect() = packet(0xE0)

    fun packet(firstByte: Int, body: ByteArray = ByteArray(0)) =
        bytes(firstByte) + encodeLength(body.size) + body

    /** 7 bits of the number per byte, smallest part first. The top bit means "another byte follows". */
    fun encodeLength(length: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var rest = length
        do {
            val lowBits = rest and 0x7F
            rest = rest shr 7
            out.write(if (rest > 0) lowBits or 0x80 else lowBits)
        } while (rest > 0)
        return out.toByteArray()
    }

    /** MQTT strings are a 2-byte length followed by the text. */
    private fun mqttString(text: String): ByteArray {
        val data = text.toByteArray()
        require(data.size <= 0xFFFF) { "Too long for an MQTT string" }
        return twoBytes(data.size) + data
    }

    private fun twoBytes(value: Int) = bytes(value shr 8, value)

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    // --- Reading ---

    /** Waits for the next packet. Throws EOFException when the connection ends. */
    fun read(input: DataInputStream): RawPacket {
        val firstByte = input.readUnsignedByte()
        val length = readLength(input)
        if (length > MAX_BODY_BYTES) throw ProtocolException("Packet of $length bytes is too large")
        // TCP may deliver a packet in pieces. readFully waits for all of them.
        return RawPacket(firstByte, ByteArray(length).also(input::readFully))
    }

    fun readLength(input: DataInputStream): Int {
        var total = 0
        for (position in 0 until 4) {
            val byte = input.readUnsignedByte()
            total += (byte and 0x7F) shl (7 * position)
            if (byte < 0x80) return total
        }
        throw ProtocolException("The length field is longer than 4 bytes")
    }

    fun decode(packet: RawPacket): IncomingPacket {
        val body = packet.body
        return when (PacketType.of(packet.firstByte)) {
            PacketType.ConnAck -> {
                requireBody(body.size == 2, "CONNACK")
                IncomingPacket.ConnAck(resultCode = body[1].toInt() and 0xFF)
            }
            PacketType.SubAck -> {
                requireBody(body.size == 3, "SUBACK") // 2-byte packet ID, then the result
                IncomingPacket.SubAck(isAccepted = body[2].toInt() and 0xFF != SUBSCRIPTION_REFUSED)
            }
            PacketType.Publish -> decodePublish(body)
            PacketType.PingResp -> IncomingPacket.PingResp
            null -> IncomingPacket.Unknown(typeCode = packet.firstByte shr 4)
        }
    }

    /**
     * Splits a PUBLISH body into its topic and payload:
     *
     *     00 03  61 2f 62  7b 7d
     *     '-3-'  'a / b'   '{ }'     topic "a/b", payload "{}"
     *
     * The topic's length is in the first 2 bytes, and the payload is everything after the topic.
     * We subscribe with QoS 0, so there is no packet ID in between.
     */
    fun decodePublish(body: ByteArray): IncomingPacket.Publish {
        requireBody(body.size >= 2, "PUBLISH")

        // The first byte counts groups of 256. "and 0xFF" gives 0..255 instead of Kotlin's -128..127.
        val first = body[0].toInt() and 0xFF
        val second = body[1].toInt() and 0xFF
        val topicLength = first * 256 + second

        val payloadStart = 2 + topicLength
        requireBody(body.size >= payloadStart, "PUBLISH")

        val topic = String(body, 2, topicLength)
        val payload = body.copyOfRange(payloadStart, body.size)
        return IncomingPacket.Publish(topic, payload)
    }

    private fun requireBody(isValid: Boolean, name: String) {
        if (!isValid) throw ProtocolException("Malformed $name")
    }
}
