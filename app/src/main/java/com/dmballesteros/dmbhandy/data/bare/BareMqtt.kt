package com.dmballesteros.dmbhandy.data.bare

import com.dmballesteros.dmbhandy.data.mqtt.PacketCodec
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * LEARNING VERSION: the whole MQTT conversation in one class. Read it from top to bottom.
 * [PacketCodec] builds the packets we send; this class sends them and reads the answers.
 * SocketMqttClient does the same job for the real app.
 *
 * [socket] is an open pipe to the printer, with its certificate already checked. We push bytes in and
 * read bytes out. Every packet, in both directions, has the same three parts:
 *
 *     [what is this?]  [how many bytes follow?]  [body]
 *
 * Every function here blocks, so don't call them on the main thread.
 */
class BareMqtt(
    private val socket: Socket,
    private val waitMillis: Int = 30_000,
    private val log: (TraceEntry) -> Unit,
) {
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = socket.getOutputStream()

    // ---- Step 1: log in -------------------------------------------------------------------------

    /** Sends CONNECT and waits for CONNACK. True if the printer accepted the code. */
    fun login(accessCode: String): Boolean {
        val packet = PacketCodec.connect(
            clientId = "dmbhandy-bare",
            username = "bblp",
            password = accessCode,
            keepAliveSeconds = 60,          // "hang up if I'm silent for well over 60 seconds"
        )
        // The code is the last thing in the packet, so hiding the last bytes hides the code.
        send("CONNECT (code hidden)", packet, hiddenBytes = accessCode.toByteArray().size)

        // The answer is always 4 bytes: 20 02 00 00. The last one is the result, and 0 means accepted.
        socket.soTimeout = 10_000
        val answer = ByteArray(4)
        input.readFully(answer)
        val isAccepted = number(answer[0]) == 0x20 && number(answer[3]) == 0
        received(if (isAccepted) "CONNACK: login accepted" else "CONNACK: login refused", answer)
        return isAccepted
    }

    // ---- Step 2: subscribe ----------------------------------------------------------------------

    /** "Send me everything you publish on this topic." The answer, SUBACK, arrives in [listen]. */
    fun subscribe(serial: String) =
        send("SUBSCRIBE", PacketCodec.subscribe("device/$serial/report"))

    // ---- Step 3: ask for the full status --------------------------------------------------------

    /** Publishes one message. The JSON has no length in front: it runs to the end of the packet. */
    fun askForStatus(serial: String) {
        val json = """{"pushing":{"sequence_id":"1","command":"pushall"}}"""
        send("PUBLISH pushall", PacketCodec.publish("device/$serial/request", json.toByteArray()))
    }

    // ---- Steps 4 and 5: read packets forever, and ping ------------------------------------------

    /** Never returns. It ends with an IOException when the socket is closed, by us or the printer. */
    fun listen() {
        socket.soTimeout = waitMillis
        var lastPing = System.nanoTime()
        var quietWaits = 0

        while (true) {
            val firstByte = try {
                input.readUnsignedByte()        // waits here until the next packet starts
            } catch (_: SocketTimeoutException) {
                null                            // nothing came, which is normal for a quiet printer
            }

            if (firstByte != null) {
                quietWaits = 0
                readRestOfPacket(firstByte)
            } else {
                quietWaits++
                if (quietWaits == 3) throw IOException("The printer stopped answering")
            }

            // The printer hangs up if we stay silent for too long, even while it is sending to us.
            if (System.nanoTime() - lastPing >= waitMillis * 1_000_000L) {
                send("PINGREQ", PacketCodec.pingRequest())
                lastPing = System.nanoTime()
            }
        }
    }

    private fun readRestOfPacket(firstByte: Int) {
        // How many bytes follow? Each byte holds 7 bits of the number, smallest part first.
        // 128 or more means another length byte follows. For dc 24:
        //     dc = 220 -> 220 - 128 = 92, and more follows
        //     24 =  36 -> 36 x 128 = 4608, and this was the last one
        //     92 + 4608 = 4700
        var length = 0
        var worth = 1
        var lengthBytes = ByteArray(0)
        do {
            if (lengthBytes.size == 4) throw IOException("The length field is too long")
            val next = input.readUnsignedByte()
            lengthBytes += byte(next)
            length += (next % 128) * worth
            worth *= 128
        } while (next >= 128)
        if (length > 1024 * 1024) throw IOException("The packet is too large")

        // TCP may deliver a packet in pieces. readFully waits until it has all of them.
        val body = ByteArray(length)
        input.readFully(body)
        val wholePacket = byte(firstByte) + lengthBytes + body

        when (firstByte / 16) {                 // the first hex digit is the type
            3 -> received(describeReport(body), wholePacket)
            9 -> received("SUBACK: " + if (number(body.last()) == 0) "subscribed" else "refused", wholePacket)
            13 -> received("PINGRESP", wholePacket)
            else -> received("Something we don't use", wholePacket)
        }
    }

    /** A report's body is [2-byte topic length][topic][JSON]. */
    private fun describeReport(body: ByteArray): String {
        if (body.size < 2) throw IOException("The report is too short")
        val topicLength = number(body[0]) * 256 + number(body[1])
        val jsonStart = 2 + topicLength
        if (body.size < jsonStart) throw IOException("The report is too short")

        val topic = String(body, 2, topicLength)
        val json = String(body, jsonStart, body.size - jsonStart)
        return "PUBLISH on $topic, ${json.length} characters of JSON:\n${json.take(120)}"
    }

    // ---- Tools ----------------------------------------------------------------------------------

    /** Pushes a finished packet into the pipe, then logs it. */
    private fun send(description: String, packet: ByteArray, hiddenBytes: Int = 0) {
        output.write(packet)
        output.flush()

        val shown = packet.copyOf()
        shown.fill('*'.code.toByte(), fromIndex = packet.size - hiddenBytes)
        log(TraceEntry.of(Direction.Sent, description, shown))
    }

    private fun received(description: String, packet: ByteArray) =
        log(TraceEntry.of(Direction.Received, description, packet))

    private fun byte(value: Int) = byteArrayOf(value.toByte())

    /** Kotlin's bytes go from -128 to 127. This gives the 0 to 255 we mean. */
    private fun number(value: Byte) = value.toInt() and 0xFF
}
