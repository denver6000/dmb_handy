package com.dmballesteros.dmbhandy.data.printer

import com.dmballesteros.dmbhandy.data.camera.WatchCamera
import com.dmballesteros.dmbhandy.data.files.DownloadFailure
import com.dmballesteros.dmbhandy.data.files.DownloadFile
import com.dmballesteros.dmbhandy.data.gcode.PrintMesh
import com.dmballesteros.dmbhandy.data.gcode.PrintShape
import com.dmballesteros.dmbhandy.data.gcode.buildPrintMesh
import com.dmballesteros.dmbhandy.data.gcode.readPrintFile
import com.dmballesteros.dmbhandy.data.mqtt.Connect
import com.dmballesteros.dmbhandy.data.mqtt.IncomingPacket
import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import com.dmballesteros.dmbhandy.data.mqtt.MqttTarget
import com.dmballesteros.dmbhandy.data.mqtt.PacketCodec
import com.dmballesteros.dmbhandy.data.mqtt.TraceEntry
import com.dmballesteros.dmbhandy.data.profile.AccessCodeResult
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.runningReduce
import java.io.File
import javax.inject.Inject

/** A reason we can't even try to connect. */
sealed class CannotConnect : Exception() {
    class NotSaved : CannotConnect()
    class NeedsAccessCode : CannotConnect()
    class NoCameraSupport(val model: PrinterModel) : CannotConnect()
}

/** Makes an empty file that we delete after use. */
fun interface TempFiles {
    fun create(): File
}

sealed interface ShapeProgress {
    class Downloading(val bytes: Long) : ShapeProgress
    data object Reading : ShapeProgress
    class Ready(val shape: PrintShape, val mesh: PrintMesh) : ShapeProgress

    /** The file has no outlines that we can show. */
    data object Empty : ShapeProgress
}

/** Turns a saved printer into its live status, camera and print. */
class PrinterRepository @Inject constructor(
    private val profiles: PrinterProfileRepository,
    private val connect: Connect,
    private val watchCamera: WatchCamera,
    private val pushAllLimiter: PushAllLimiter,
    private val downloadFile: DownloadFile,
    private val tempFiles: TempFiles,
) {
    /**
     * Collecting this connects to the printer, and stopping disconnects. The first value comes right
     * after login and is empty. After that, each value is everything the printer has told us so far.
     *
     * [commands] are sent to the printer as they come, over the same connection.
     *
     * [onTrace] receives every packet for display. It can be called from any thread.
     *
     * @throws CannotConnect when the profile can't be used
     * @throws MqttFailure when connecting fails or the connection is lost
     */
    fun status(profileId: Long, commands: Flow<String> = emptyFlow(), onTrace: (TraceEntry) -> Unit = {}): Flow<PrinterStatus> = flow {
        val target = targetFor(profileId, BambuProtocol.MQTT_PORT)
        onTrace.note("Connecting to ${target.host}:${target.port}")

        // Apart from the requests, as those may wait for minutes.
        val sent = commands.map { PacketCodec.publish(BambuProtocol.requestTopic(target.serial), it.toByteArray()) }
        emitAll(
            connect(target, outgoing = merge(requests(target.serial, onTrace), sent), onTrace)
                .mapNotNull { packet -> statusIn(packet) }
                .runningReduce { known, update -> known.mergedWith(update) },
        )
    }.conflate() // Each value is complete, so a slow screen can skip to the newest one.

    /**
     * The camera, as one JPEG after another. It has its own connection, separate from [status], and
     * fails in the same ways.
     */
    fun camera(profileId: Long, onTrace: (TraceEntry) -> Unit = {}): Flow<ByteArray> = flow {
        val target = targetFor(profileId, BambuProtocol.CAMERA_PORT)
        // An unknown model may still have this kind of camera, so only stop when we know it doesn't.
        val model = PrinterModel.fromSerial(target.serial)
        if (model != null && model.support != Support.Full) throw CannotConnect.NoCameraSupport(model)
        emitAll(watchCamera(target, onTrace))
    }

    /**
     * Downloads the G-code of a [job] and works out its shape. It only reads, over a third connection. Fails in
     * the same ways as [status], and with [DownloadFailure] when the printer won't send the file.
     */
    fun printShape(profileId: Long, job: PrintJob, onTrace: (TraceEntry) -> Unit = {}): Flow<ShapeProgress> = flow {
        val target = targetFor(profileId, BambuProtocol.FILES_PORT)
        val file = tempFiles.create()
        try {
            emitAll(downloadFile(target, job.possiblePaths(), file, onTrace).map { ShapeProgress.Downloading(it) })
            emit(ShapeProgress.Reading)
            val shape = readPrintFile(file, job.plate)
            val mesh = shape?.let(::buildPrintMesh)
            emit(if (mesh != null) ShapeProgress.Ready(shape, mesh) else ShapeProgress.Empty)
        } finally {
            file.delete()
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun targetFor(profileId: Long, port: Int): MqttTarget {
        val profile = profiles.get(profileId) ?: throw CannotConnect.NotSaved()
        val accessCode = when (val result = profiles.accessCode(profileId)) {
            is AccessCodeResult.Available -> result.code
            AccessCodeResult.MustReenter -> throw CannotConnect.NeedsAccessCode()
        }
        return MqttTarget(profile.host, port, profile.serial, BambuProtocol.USERNAME, accessCode)
    }

    /** What we send: subscribe, then ask for the full status now or as soon as the limit allows. */
    private fun requests(serial: String, onTrace: (TraceEntry) -> Unit): Flow<ByteArray> = flow {
        emit(PacketCodec.subscribe(BambuProtocol.reportTopic(serial)))
        while (!pushAllLimiter.tryAcquire(serial)) {
            val wait = pushAllLimiter.millisUntilAllowed(serial)
            onTrace.note("Asked for the full status less than 5 minutes ago. Asking again in ${wait / 1000} s")
            delay(wait)
        }
        emit(PacketCodec.publish(BambuProtocol.requestTopic(serial), BambuProtocol.PUSH_ALL.toByteArray()))
    }
}

/** What a packet tells us about the printer, or null if nothing. */
private fun statusIn(packet: IncomingPacket): PrinterStatus? = when (packet) {
    is IncomingPacket.ConnAck -> PrinterStatus() // logged in, but nothing known yet
    is IncomingPacket.Publish -> parseStatus(packet.payload)
    else -> null
}

private fun ((TraceEntry) -> Unit).note(text: String) = this(TraceEntry(TraceEntry.Direction.Local, text))
