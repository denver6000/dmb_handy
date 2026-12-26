package com.dmballesteros.dmbhandy.data.mqtt

/**
 * The MQTT packets a server can send us. The type is the top 4 bits of a packet's first byte; the
 * bottom 4 are flags.
 */
enum class PacketType(val code: Int) {
    ConnAck(2),
    Publish(3),
    SubAck(9),
    PingResp(13);

    companion object {
        fun of(firstByte: Int): PacketType? = entries.find { it.code == firstByte shr 4 }
    }
}
