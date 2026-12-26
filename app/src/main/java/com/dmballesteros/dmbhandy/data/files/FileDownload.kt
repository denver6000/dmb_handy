package com.dmballesteros.dmbhandy.data.files

import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.MqttTarget
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry.Direction
import com.dmballesteros.dmbhandy.data.mqtt.closeWhenStopped
import com.dmballesteros.dmbhandy.data.mqtt.unlessStopped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Socket

private const val MASKED_CODE = "********"
private const val SILENCE_LIMIT_MILLIS = 20_000
private const val LONGEST_ANSWER = 8_192
private const val LARGEST_FILE = 300L * 1024 * 1024

/** Opens the two connections that a file transfer needs. The parts are separate because of their order. */
interface FileSockets {
    /** Blocks. Throws [MqttFailure]. Nothing on this connection is encrypted yet. */
    fun open(host: String, port: Int): Socket

    /**
     * Encrypts a connection, and proves that the other end is the printer with this [serial].
     *
     * TLS can continue an earlier session instead of starting over, and some FTP servers insist on that for the
     * file connection, as proof that both come from the same app. Sessions are remembered by address and port,
     * so [sessionPort] is always the port of the first connection.
     */
    fun secure(raw: Socket, host: String, sessionPort: Int, serial: String): Socket
}

/** [downloadFile] without its settings, so that tests can use another function in its place. */
fun interface DownloadFile {
    operator fun invoke(target: MqttTarget, paths: List<String>, into: File, onTrace: (TraceEntry) -> Unit): Flow<Long>
}

/** The printer answered, but we can't have the file. */
sealed class DownloadFailure(message: String) : IOException(message) {
    class NotFound : DownloadFailure("The file isn't on the printer")
    class TooLarge : DownloadFailure("The file is too large")
    class Refused(answer: String) : DownloadFailure("Refused: $answer")
}

/**
 * Downloads the first of the [paths] that exists, over FTP inside TLS. This only reads: it can't change
 * anything on the printer.
 *
 * FTP uses two connections. We ask for the file on the first one, and it arrives on the second:
 *
 *     1: USER bblp, PASS ...      log in
 *     1: PBSZ 0, PROT P           encrypt the second connection too
 *     1: TYPE I                   send the bytes unchanged
 *     1: PASV                     "227 ... (10,0,0,5,8,1)": connect to port 8 * 256 + 1
 *     1: RETR /Benchy.gcode.3mf   "150": here it comes
 *     2: the file, until the printer hangs up
 *     1:                          "226": that was all of it
 *
 * Collecting it connects, and stopping closes both. Each value is the number of bytes so far. It ends when the
 * whole file is in [into].
 *
 * @throws MqttFailure when connecting fails or the connection is lost
 * @throws DownloadFailure when the printer won't send the file
 */
fun downloadFile(
    target: MqttTarget,
    paths: List<String>,
    into: File,
    onTrace: (TraceEntry) -> Unit,
    sockets: FileSockets,
): Flow<Long> = channelFlow {
    val raw = unlessStopped { sockets.open(target.host, target.port) }
    launch(start = CoroutineStart.UNDISPATCHED) { closeWhenStopped(raw) }
    unlessStopped {
        orFailed {
            // This also checks the certificate, before the access code is sent.
            val control = ControlConnection(sockets.secure(raw, target.host, target.port, target.serial), onTrace)
            control.logIn(target)
            val found = paths.any { path -> receive(control, target, path, into, sockets) { trySend(it) } }
            if (!found) throw DownloadFailure.NotFound()
        }
    }
    coroutineContext.cancelChildren() // closes the connections, which would otherwise keep this running
}.conflate().flowOn(Dispatchers.IO)

/** Returns false if the printer doesn't have this file. */
private fun CoroutineScope.receive(
    control: ControlConnection,
    target: MqttTarget,
    path: String,
    into: File,
    sockets: FileSockets,
    onReceived: (Long) -> Unit,
): Boolean {
    val port = passivePort(control.ask("PASV", 227))
    // The answer also has an address, but the file has to come from the same printer.
    val raw = sockets.open(target.host, port)
    launch(start = CoroutineStart.UNDISPATCHED) { closeWhenStopped(raw) }
    raw.use {
        val answer = control.ask("RETR $path")
        if (answer.code == 550) return false
        if (answer.code != 125 && answer.code != 150) throw DownloadFailure.Refused(answer.text)

        val data = sockets.secure(raw, target.host, target.port, target.serial)
        data.soTimeout = SILENCE_LIMIT_MILLIS
        into.outputStream().use { file -> data.getInputStream().copyInto(file::write, onReceived) }
    }
    control.expect(226, 250) // A cut off file ends the same way as a complete one, so this is how we know.
    return true
}

private fun InputStream.copyInto(write: (ByteArray, Int, Int) -> Unit, onReceived: (Long) -> Unit) {
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) return
        received += count
        if (received > LARGEST_FILE) throw DownloadFailure.TooLarge()
        write(buffer, 0, count)
        onReceived(received)
    }
}

private class Answer(val code: Int, val text: String)

/** The first connection: we send a line, and the printer answers with a number and some text. */
private class ControlConnection(private val socket: Socket, private val onTrace: (TraceEntry) -> Unit) {
    private val input: InputStream
    private val output = socket.getOutputStream()

    init {
        socket.soTimeout = SILENCE_LIMIT_MILLIS
        input = socket.getInputStream().buffered()
    }

    fun logIn(target: MqttTarget) {
        expect(220)
        try {
            if (ask("USER ${target.username}", 331, 230).code == 331) ask("PASS ${target.password}", 230)
        } catch (e: DownloadFailure.Refused) {
            throw MqttFailure.ClosedDuringLogin(e)
        }
        ask("PBSZ 0", 200)
        ask("PROT P", 200)
        ask("TYPE I", 200)
    }

    /** Without [accepted], any answer is fine. */
    fun ask(command: String, vararg accepted: Int): Answer {
        // A line break would let a file name add commands of its own.
        if (command.any { it < ' ' }) throw DownloadFailure.Refused("unusable file name")
        val shown = if (command.startsWith("PASS ")) "PASS $MASKED_CODE" else command
        onTrace(TraceEntry(Direction.Sent, "Files: $shown"))
        output.write("$command\r\n".toByteArray())
        output.flush()
        return expect(*accepted)
    }

    fun expect(vararg accepted: Int): Answer {
        val answer = read()
        onTrace(TraceEntry(Direction.Received, "Files: ${answer.text}"))
        if (accepted.isNotEmpty() && answer.code !in accepted) throw DownloadFailure.Refused(answer.text)
        return answer
    }

    /** "220 Hello", or several lines that start with "220-" and end with one that starts with "220 ". */
    private fun read(): Answer {
        val first = readLine()
        val code = first.take(3).toIntOrNull() ?: throw DownloadFailure.Refused(first)
        if (first.getOrNull(3) == '-') while (!readLine().startsWith("$code ")) Unit
        return Answer(code, first)
    }

    private fun readLine(): String {
        val line = java.io.ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte < 0) throw IOException("The printer closed the connection")
            if (byte == '\n'.code) return line.toString("UTF-8").trimEnd('\r')
            if (line.size() >= LONGEST_ANSWER) throw DownloadFailure.Refused("answer is too long")
            line.write(byte)
        }
    }
}

private val PASSIVE_ANSWER = Regex("""(\d+),(\d+),(\d+),(\d+),(\d+),(\d+)""")

private fun passivePort(answer: Answer): Int {
    val numbers = PASSIVE_ANSWER.find(answer.text)?.groupValues?.drop(1)?.map(String::toInt)
    val port = numbers?.let { it[4] * 256 + it[5] }
    if (port == null || port !in 1..65535) throw DownloadFailure.Refused(answer.text)
    return port
}

private inline fun <T> orFailed(action: () -> T): T = try {
    action()
} catch (e: IOException) {
    throw if (e is DownloadFailure || e is MqttFailure) e else MqttFailure.ConnectionLost(e)
}
