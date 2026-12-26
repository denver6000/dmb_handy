package com.dmballesteros.dmbhandy.data.camera

import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.MqttTarget
import com.dmballesteros.dmbhandy.data.mqtt.SocketConnector
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import com.dmballesteros.dmbhandy.data.mqtt.closeWhenStopped
import com.dmballesteros.dmbhandy.data.mqtt.orLost
import com.dmballesteros.dmbhandy.data.mqtt.unlessStopped
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.IOException
import java.net.ProtocolException
import java.net.Socket
import java.net.SocketTimeoutException

private const val MASKED_CODE = "********"

/** [cameraPictures] without its settings, so that tests can use another function in its place. */
fun interface WatchCamera {
    operator fun invoke(target: MqttTarget, onTrace: (TraceEntry) -> Unit): Flow<ByteArray>
}

/**
 * The printer's camera, as one JPEG after another.
 *
 * Collecting it connects and logs in, and stopping closes the socket. A slow collector skips to the
 * newest picture instead of falling behind.
 *
 * [onTrace] receives the login and the first picture. It can be called from any thread.
 *
 * @throws MqttFailure when connecting fails or the connection is lost
 */
fun cameraPictures(
    target: MqttTarget,
    onTrace: (TraceEntry) -> Unit,
    openSocket: SocketConnector,
    silenceLimitMillis: Int = 30_000,
): Flow<ByteArray> = channelFlow {
    // 1. Open the socket. This also checks the certificate, before the access code is sent.
    val socket = unlessStopped { openSocket.connect(target.host, target.port, target.serial) }
    launch(start = CoroutineStart.UNDISPATCHED) { closeWhenStopped(socket) }
    ensureActive()

    val input = unlessStopped {
        orLost {
            socket.soTimeout = silenceLimitMillis
            DataInputStream(socket.getInputStream().buffered())
        }
    }

    // 2. Log in. A good login gets no answer: the pictures simply start.
    send(unlessStopped { logIn(socket, input, target, onTrace) })

    // 3. Receive, until the read fails.
    while (true) {
        send(unlessStopped { orLost { readFrame(input) } }.jpeg)
    }
}.conflate().flowOn(Dispatchers.IO)

/** Returns the first picture, which is how we know that the login worked. */
private fun logIn(
    socket: Socket,
    input: DataInputStream,
    target: MqttTarget,
    onTrace: (TraceEntry) -> Unit,
): ByteArray {
    // The log gets a separate packet that never contained the real code.
    onTrace(TraceEntry.of(Direction.Sent, "Camera login (code hidden)", cameraLogin(target.username, MASKED_CODE)))
    val frame = try {
        socket.getOutputStream().run {
            write(cameraLogin(target.username, target.password))
            flush()
        }
        readFrame(input)
    } catch (e: ProtocolException) {
        throw MqttFailure.InvalidPacket(e)
    } catch (e: SocketTimeoutException) {
        throw MqttFailure.ConnectionLost(e)
    } catch (e: IOException) {
        throw MqttFailure.ClosedDuringLogin(e)
    }
    onTrace(TraceEntry.of(Direction.Received, "First picture: ${frame.jpeg.size} bytes", frame.header + frame.jpeg))
    return frame.jpeg
}
