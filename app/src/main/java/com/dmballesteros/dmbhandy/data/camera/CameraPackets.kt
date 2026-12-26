package com.dmballesteros.dmbhandy.data.camera

import java.io.DataInputStream
import java.net.ProtocolException
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val LOGIN_BYTES = 80
private const val TEXT_BYTES = 32
private const val HEADER_BYTES = 16

// Pictures are 1280x720, so a larger size means we misread the header. Stops us reserving that memory.
private const val MAX_PICTURE_BYTES = 4 * 1024 * 1024

/** One picture as sent: [header] says how many bytes [jpeg] has. */
class CameraFrame(val header: ByteArray, val jpeg: ByteArray)

/** The only packet we send. Unlike MQTT, the camera puts the small part of a number first. */
fun cameraLogin(username: String, accessCode: String): ByteArray =
    ByteBuffer.allocate(LOGIN_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(0x40) // bytes after the header: two texts of 32
        .putInt(0x3000) // type: login
        .putInt(0)
        .putInt(0)
        .put(padded(username))
        .put(padded(accessCode))
        .array()

/** The texts have no length in front. They always take 32 bytes, filled up with zeros. */
private fun padded(text: String): ByteArray {
    val bytes = text.toByteArray()
    require(bytes.size <= TEXT_BYTES) { "Too long for a camera login" }
    return bytes.copyOf(TEXT_BYTES)
}

/** Waits for one whole picture. */
fun readFrame(input: DataInputStream): CameraFrame {
    val header = ByteArray(HEADER_BYTES).also(input::readFully)
    val size = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt()
    if (size !in 2..MAX_PICTURE_BYTES) throw ProtocolException("Picture size is $size")

    val jpeg = ByteArray(size).also(input::readFully)
    val isJpeg = jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()
    if (!isJpeg) throw ProtocolException("Expected a JPEG")
    return CameraFrame(header, jpeg)
}
