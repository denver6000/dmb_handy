package com.dmballesteros.dmbhandy.data.mqtt

import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.ProtocolException
import java.net.Socket
import java.net.SocketTimeoutException

private const val KEEP_ALIVE_SECONDS = 60
private const val LOGIN_TIMEOUT_MILLIS = 10_000
private const val MASKED_PASSWORD = "********"

// Two clients with the same ID would keep disconnecting each other.
private val clientId = "dmbhandy" + List(8) { (('a'..'z') + ('0'..'9')).random() }.joinToString("")

/** [connection] without its settings, so that tests can use another function in its place. */
fun interface Connect {
    operator fun invoke(
        target: MqttTarget,
        outgoing: Flow<ByteArray>,
        onTrace: (TraceEntry) -> Unit,
    ): Flow<IncomingPacket>
}

/**
 * A whole MQTT connection: packets to send go in, received packets come out.
 *
 * Collecting it connects and logs in. The first packet out is always an accepted ConnAck. Stopping
 * closes the socket.
 *
 * [onTrace] receives every packet for display. It can be called from any thread.
 *
 * @throws MqttFailure when connecting fails or the connection is lost
 */
fun connection(
    target: MqttTarget,
    outgoing: Flow<ByteArray>,
    onTrace: (TraceEntry) -> Unit,
    openSocket: SocketConnector,
    pingIntervalMillis: Long = 30_000,
    silenceLimitMillis: Int = 90_000, // three unanswered pings
): Flow<IncomingPacket> = channelFlow {
    // 1. Open the socket. This also checks the certificate, before the access code is sent.
    val socket = unlessStopped { openSocket.connect(target.host, target.port, target.serial) }
    launch(start = CoroutineStart.UNDISPATCHED) { closeWhenStopped(socket) }
    ensureActive()
    onTrace(TraceEntry(Direction.Local, "Certificate OK: this is ${target.serial}"))

    // 2. Log in.
    val (input, output) = unlessStopped {
        orLost {
            socket.soTimeout = LOGIN_TIMEOUT_MILLIS
            DataInputStream(socket.getInputStream().buffered()) to socket.getOutputStream()
        }
    }
    send(unlessStopped { logIn(input, output, target, onTrace) })
    unlessStopped { orLost { socket.soTimeout = silenceLimitMillis } }

    // 3. Send. Only this coroutine writes, so the bytes of two packets can't mix.
    launch {
        merge(outgoing, pings(pingIntervalMillis)).collect { packet ->
            this@channelFlow.unlessStopped { orLost { output.writePacket(packet) } }
            onTrace(TraceEntry.of(Direction.Sent, describeSent(packet), packet))
        }
    }

    // 4. Receive, until the read fails.
    while (true) {
        val packet = unlessStopped { orLost { receive(input, onTrace) } }
        if (packet is IncomingPacket.SubAck && !packet.isAccepted) throw MqttFailure.SubscriptionRefused()
        send(packet)
    }
}.flowOn(Dispatchers.IO)

private fun pings(intervalMillis: Long): Flow<ByteArray> = flow {
    while (true) {
        delay(intervalMillis)
        emit(PacketCodec.pingRequest())
    }
}

private fun logIn(
    input: DataInputStream,
    output: OutputStream,
    target: MqttTarget,
    onTrace: (TraceEntry) -> Unit,
): IncomingPacket.ConnAck {
    fun loginPacket(password: String) = PacketCodec.connect(clientId, target.username, password, KEEP_ALIVE_SECONDS)

    // The log gets a separate packet that never contained the real password.
    onTrace(TraceEntry.of(Direction.Sent, "CONNECT (code hidden)", loginPacket(MASKED_PASSWORD)))
    val answer = try {
        output.writePacket(loginPacket(target.password))
        receive(input, onTrace)
    } catch (e: ProtocolException) {
        throw MqttFailure.InvalidPacket(e)
    } catch (e: SocketTimeoutException) {
        throw MqttFailure.ConnectionLost(e)
    } catch (e: IOException) {
        throw MqttFailure.ClosedDuringLogin(e)
    }

    if (answer !is IncomingPacket.ConnAck) throw MqttFailure.InvalidPacket(ProtocolException("Expected CONNACK first"))
    if (!answer.isAccepted) throw MqttFailure.LoginRefused(answer.resultCode)
    return answer
}

/** Waits for one packet. */
private fun receive(input: DataInputStream, onTrace: (TraceEntry) -> Unit): IncomingPacket {
    val raw = PacketCodec.read(input)
    val packet = PacketCodec.decode(raw)
    val bytes = PacketCodec.packet(raw.firstByte, raw.body)
    onTrace(TraceEntry.of(Direction.Received, packet.describe(bytes.size), bytes))
    return packet
}

private fun OutputStream.writePacket(packet: ByteArray) {
    write(packet)
    flush()
}

private fun describeSent(packet: ByteArray) = when (packet[0].toInt() and 0xFF) {
    0x30 -> "PUBLISH"
    0x82 -> "SUBSCRIBE"
    0xC0 -> "PINGREQ"
    else -> "Packet"
}

/** Stopping a coroutine doesn't interrupt a waiting read, but closing the socket does. */
internal suspend fun closeWhenStopped(socket: Socket) {
    try {
        awaitCancellation()
    } finally {
        try {
            socket.close()
        } catch (_: IOException) {
            // Nothing left to release.
        }
    }
}

/** Closing the socket ourselves also makes [action] fail. That isn't a real failure, so it is hidden. */
internal inline fun <T> CoroutineScope.unlessStopped(action: () -> T): T = try {
    action()
} catch (failure: MqttFailure) {
    ensureActive()
    throw failure
}

internal inline fun <T> orLost(action: () -> T): T = try {
    action()
} catch (e: ProtocolException) {
    throw MqttFailure.InvalidPacket(e)
} catch (e: IOException) {
    throw MqttFailure.ConnectionLost(e)
}
