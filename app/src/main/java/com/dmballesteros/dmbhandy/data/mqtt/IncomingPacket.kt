package com.dmballesteros.dmbhandy.data.mqtt

/** A packet from the server, decoded. */
sealed interface IncomingPacket {
    /** The answer to our login. */
    data class ConnAck(val resultCode: Int) : IncomingPacket {
        val isAccepted get() = resultCode == 0
    }

    /** The answer to a subscription. */
    data class SubAck(val isAccepted: Boolean) : IncomingPacket

    /** A message on a topic we subscribed to. */
    class Publish(val topic: String, val payload: ByteArray) : IncomingPacket

    /** The answer to our ping. */
    data object PingResp : IncomingPacket

    /** A type we don't use. */
    data class Unknown(val typeCode: Int) : IncomingPacket
}
