package com.dmballesteros.dmbhandy.data.mqtt

import kotlinx.coroutines.flow.Flow

interface MqttClient {
    /**
     * Connects, logs in and runs [block]. The connection closes when the block ends, fails or is
     * cancelled.
     *
     * [onTrace] receives every packet for display. It can be called from any thread.
     *
     * @throws MqttFailure when connecting fails or the connection is lost
     */
    suspend fun connect(
        target: MqttTarget,
        onTrace: (TraceEntry) -> Unit = {},
        block: suspend MqttSession.() -> Unit,
    )
}

interface MqttSession {
    /** Reads from the connection while collected, so collect it only once. */
    val messages: Flow<IncomingPacket.Publish>

    suspend fun subscribe(topic: String)

    suspend fun publish(topic: String, payload: ByteArray)
}

/** Not a data class, so the password can't end up in a log through toString(). */
class MqttTarget(
    val host: String,
    val port: Int,
    /** Must match the name in the server's certificate. */
    val serial: String,
    val username: String,
    val password: String,
)

/** One line for a connection log. */
data class TraceEntry(val direction: Direction, val description: String, val hex: String = "") {
    enum class Direction { Sent, Received, Local }

    companion object {
        private const val HEX_BYTES = 48

        fun of(direction: Direction, description: String, packet: ByteArray): TraceEntry {
            val hex = packet.take(HEX_BYTES).joinToString(" ") { "%02x".format(it) }
            return TraceEntry(direction, description, if (packet.size > HEX_BYTES) "$hex ..." else hex)
        }
    }
}
