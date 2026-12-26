package com.dmballesteros.dmbhandy.data.mqtt

import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.IOException
import java.net.ProtocolException
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject
import kotlin.concurrent.withLock

/** Opens a connection that is already proven to belong to the printer with this serial. */
fun interface SocketConnector {
    /** Blocks. Throws [MqttFailure]. */
    fun connect(host: String, port: Int, serial: String): Socket
}

private const val KEEP_ALIVE_SECONDS = 60
private const val LOGIN_TIMEOUT_MILLIS = 10_000
private const val PING_INTERVAL_MILLIS = 30_000L
private const val SILENCE_LIMIT_MILLIS = 90_000 // three unanswered pings
private const val MASKED_PASSWORD = "********"

/**
 * The class version of [connection], which the app now uses instead. Kept until that one has worked
 * with the real printer.
 */
class SocketMqttClient internal constructor(
    private val connector: SocketConnector,
    private val pingIntervalMillis: Long,
    private val silenceLimitMillis: Int,
) : MqttClient {
    @Inject
    constructor(connector: SocketConnector) : this(connector, PING_INTERVAL_MILLIS, SILENCE_LIMIT_MILLIS)

    // Two clients with the same ID would keep disconnecting each other.
    private val clientId = "dmbhandy" + List(8) { (('a'..'z') + ('0'..'9')).random() }.joinToString("")

    override suspend fun connect(
        target: MqttTarget,
        onTrace: (TraceEntry) -> Unit,
        block: suspend MqttSession.() -> Unit,
    ) {
        try {
            withContext(Dispatchers.IO) {
                val socket = connector.connect(target.host, target.port, target.serial)
                val connection = Connection(socket, onTrace)

                // Cancelling a coroutine doesn't interrupt a blocked read, but closing the socket does.
                // UNDISPATCHED makes sure this starts, even if we were cancelled while connecting.
                val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        connection.close()
                    }
                }
                ensureActive()
                onTrace(TraceEntry(Direction.Local, "Certificate OK: this is ${target.serial}"))

                connection.logIn(target)
                val pinger = launch {
                    while (true) {
                        delay(pingIntervalMillis)
                        connection.send("PINGREQ", PacketCodec.pingRequest())
                    }
                }
                connection.block()
                pinger.cancel()
                closer.cancel()
            }
        } catch (failure: MqttFailure) {
            // Closing the socket on cancellation also fails the read. That isn't a real failure.
            currentCoroutineContext().ensureActive()
            throw failure
        }
    }

    private inner class Connection(
        private val socket: Socket,
        private val onTrace: (TraceEntry) -> Unit,
    ) : MqttSession {
        private val input = DataInputStream(socket.getInputStream().buffered())
        private val output = socket.getOutputStream()

        /** Keeps the bytes of a ping and another packet from mixing. */
        private val writeLock = ReentrantLock()

        fun logIn(target: MqttTarget) {
            socket.soTimeout = LOGIN_TIMEOUT_MILLIS
            fun connectPacket(password: String) =
                PacketCodec.connect(clientId, target.username, password, KEEP_ALIVE_SECONDS)

            val answer = try {
                // The log gets a separate packet that never contained the real password.
                onTrace(TraceEntry.of(Direction.Sent, "CONNECT (code hidden)", connectPacket(MASKED_PASSWORD)))
                write(connectPacket(target.password))
                receive()
            } catch (e: ProtocolException) {
                throw MqttFailure.InvalidPacket(e)
            } catch (e: SocketTimeoutException) {
                throw MqttFailure.ConnectionLost(e)
            } catch (e: IOException) {
                throw MqttFailure.ClosedDuringLogin(e)
            }

            if (answer !is IncomingPacket.ConnAck) {
                throw MqttFailure.InvalidPacket(ProtocolException("Expected CONNACK first"))
            }
            if (!answer.isAccepted) throw MqttFailure.LoginRefused(answer.resultCode)
            socket.soTimeout = silenceLimitMillis
        }

        override val messages: Flow<IncomingPacket.Publish> = flow {
            while (true) {
                val packet = orLost { receive() }
                if (packet is IncomingPacket.SubAck && !packet.isAccepted) throw MqttFailure.SubscriptionRefused()
                if (packet is IncomingPacket.Publish) emit(packet)
            }
        }.flowOn(Dispatchers.IO)

        override suspend fun subscribe(topic: String) = send("SUBSCRIBE $topic", PacketCodec.subscribe(topic))

        override suspend fun publish(topic: String, payload: ByteArray) =
            send("PUBLISH $topic", PacketCodec.publish(topic, payload))

        suspend fun send(description: String, packet: ByteArray) = withContext(Dispatchers.IO) {
            orLost { write(packet) }
            onTrace(TraceEntry.of(Direction.Sent, description, packet))
        }

        fun close() {
            // Saying goodbye is optional, so skip it rather than wait for a write that is stuck.
            if (writeLock.tryLock()) {
                try {
                    output.write(PacketCodec.disconnect())
                    output.flush()
                } catch (_: IOException) {
                    // Already gone.
                } finally {
                    writeLock.unlock()
                }
            }
            try {
                socket.close()
            } catch (_: IOException) {
                // Nothing left to release.
            }
        }

        private fun write(packet: ByteArray) = writeLock.withLock {
            output.write(packet)
            output.flush()
        }

        private fun receive(): IncomingPacket {
            val raw = PacketCodec.read(input)
            val packet = PacketCodec.decode(raw)
            val bytes = PacketCodec.packet(raw.firstByte, raw.body)
            onTrace(TraceEntry.of(Direction.Received, packet.describe(bytes.size), bytes))
            return packet
        }

        private inline fun <T> orLost(action: () -> T): T = try {
            action()
        } catch (e: ProtocolException) {
            throw MqttFailure.InvalidPacket(e)
        } catch (e: IOException) {
            throw MqttFailure.ConnectionLost(e)
        }
    }
}

internal fun IncomingPacket.describe(size: Int) = when (this) {
    is IncomingPacket.ConnAck -> if (isAccepted) "CONNACK: login accepted" else "CONNACK: refused ($resultCode)"
    is IncomingPacket.SubAck -> if (isAccepted) "SUBACK: subscribed" else "SUBACK: refused"
    is IncomingPacket.Publish -> "PUBLISH: $size bytes"
    IncomingPacket.PingResp -> "PINGRESP"
    is IncomingPacket.Unknown -> "Packet type $typeCode (ignored)"
}
