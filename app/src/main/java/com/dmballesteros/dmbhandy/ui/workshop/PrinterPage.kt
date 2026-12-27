package com.dmballesteros.dmbhandy.ui.workshop

import com.dmballesteros.dmbhandy.data.printer.AmsSlot
import com.dmballesteros.dmbhandy.data.printer.AmsUnit
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.ui.printer.CameraState
import com.dmballesteros.dmbhandy.ui.printer.ConnectionStatus
import com.dmballesteros.dmbhandy.ui.printer.PrintViewState
import com.dmballesteros.dmbhandy.ui.printer.PrinterUiState
import com.dmballesteros.dmbhandy.ui.printer.argbOf
import com.dmballesteros.dmbhandy.ui.printer.colorName
import com.dmballesteros.dmbhandy.ui.printer.formatMinutes
import kotlin.math.roundToInt

private val AMBER = rgb(0xFFB23E)
private const val PAUSED = "PAUSE"

/** One printer and everything we know about it, in the words of the design. */
data class PrinterPage(
    val id: Long,
    val name: String,
    /** Null for a model we don't know, which is drawn like a P1S. */
    val model: PrinterModel?,
    val state: PrinterUiState,
    val print: PrintViewState = PrintViewState.None,
    val camera: CameraState = CameraState.Off,
    val host: String = "",
    val serial: String = "",
) {
    private val status: PrinterStatus? get() = state.printer
    private val ready get() = print as? PrintViewState.Ready

    val isOnline get() = status != null
    val isOpen get() = model == PrinterModel.A1 || model == PrinterModel.A1Mini
    val isPrinting get() = status?.job != null
    val isPaused get() = status?.printState == PAUSED
    val canStop get() = status?.canStop == true
    val hasShape get() = ready != null

    /** What a question about stopping is about. Another print needs a new question. */
    val stoppable: Any? get() = status?.takeIf { it.canStop }?.let { it.job ?: it.printState }

    /** Null when the printer didn't say. */
    val isLightOn get() = status?.isLightOn

    /** By filament laid down when we know the shape, as that follows the 3D print. Otherwise the printer's own number. */
    val percent: Int?
        get() {
            val shape = ready?.shape
            val layer = status?.layer
            return if (shape != null && layer != null) (shape.progressAt(layer, status?.progress) * 100).roundToInt() else status?.progress
        }
    val layer get() = status?.layer ?: 0
    val layers get() = status?.totalLayers ?: 0

    private val stateWord
        get() = when {
            isPaused -> "Paused"
            isPrinting -> "Printing"
            status?.printState == "FINISH" -> "Finished"
            status?.printState == "FAILED" -> "Stopped"
            status?.printState == "PREPARE" -> "Preparing"
            else -> "Ready"
        }

    /** Under the name in the room, followed by [shortPercent]. Apart, so a long print name can't push that away. */
    val shortStatus
        get() = when {
            !isOnline && state.problem == null -> "Connecting…"
            !isOnline -> "Can’t connect"
            isPrinting -> status?.job?.title.orEmpty()
            else -> stateWord
        }

    val shortPercent get() = percent?.takeIf { isPrinting }?.let { "$it%" }

    /** Under the name when looking at this printer. */
    val longStatus
        get() = when {
            !isOnline -> if (state.status == ConnectionStatus.Connecting) "Trying to connect…" else "Not connected"
            isPrinting && !isPaused -> "Printing ${status?.job?.title}"
            else -> stateWord
        }

    /** In the large panel: the percentage, or a word when nothing prints. */
    val headline get() = if (isPrinting) null else stateWord
    val timeLeft: String?
        get() = status?.remainingMinutes?.takeIf { isPrinting }?.let(::formatMinutes)

    val nozzle get() = Heat.of(status?.nozzleTemp, status?.nozzleTarget, usual = 220.0)
    val bed get() = Heat.of(status?.bedTemp, status?.bedTarget, usual = 60.0)

    /** The unit that is in use, as the panel has room for one. */
    private val unit: AmsUnit?
        get() = status?.ams?.let { ams ->
            val units = ams.units.orEmpty()
            units.find { unit -> unit.slots.orEmpty().any { ams.isActive(unit, it) } } ?: units.firstOrNull()
        }
    private val activeSlot get() = unit?.let { unit -> unit.slots.orEmpty().indexOfFirst { status?.ams?.isActive(unit, it) == true }.takeIf { it >= 0 } }

    val hasAms get() = unit != null
    val amsName get() = unit?.let { amsKind(it, isOpen) }.orEmpty()
    val isLite get() = amsName == AMS_LITE
    val spools get() = unit?.slots.orEmpty().mapIndexed { i, slot -> SpoolLook(slot.type?.takeIf { it.isNotBlank() }, solidColor(slot), i == activeSlot) }
    val inUse get() = activeSlot?.let { "Slot ${it + 1} in use" }

    /** From 5, the driest, to 1. Null when this kind of AMS doesn't measure it. */
    val humidity get() = unit?.humidity?.takeIf { !isLite && it in 1..5 }

    // An AMS without a sensor may send 0.
    val amsTemperature get() = unit?.temperature?.takeIf { !isLite && it > 0 }

    private val activeSpool: AmsSlot?
        get() = if (status?.ams?.isOutsideSpoolActive == true) status?.outsideSpool else activeSlot?.let { unit?.slots?.get(it) }
    val filament get() = activeSpool?.let { spool -> listOfNotNull(solidColor(spool)?.let(::colorName), spool.type).joinToString(" ") }.orEmpty()
    val color: Int get() = activeSpool?.let(::solidColor) ?: AMBER

    /** [shownLayer] is the layer chosen with the slider, if any. */
    fun look(shownLayer: Int?) = PrinterLook(
        id, isOpen, isOnline, isMoving = isPrinting && !isPaused,
        ams = if (isOnline && hasAms) AmsLook(spools.map { it.color }, activeSlot, isLite) else null,
        print = ready?.mesh, layer = shownLayer ?: layer, color = color,
    )
}

data class SpoolLook(val type: String?, val color: Int?, val isActive: Boolean) {
    val name get() = color?.let(::colorName).orEmpty()
}

/** Null for an empty slot. A clear filament is drawn as light grey. */
private fun solidColor(slot: AmsSlot): Int? {
    if (!slot.hasFilament) return null
    val color = argbOf(slot.color) ?: return rgb(0xB8C4CC)
    return if (color ushr 24 == 0) rgb(0xDDE3E7) else color or (0xFF shl 24)
}

/** A temperature, with [warmth] from 0, cold, to 1, as hot as it should be. */
data class Heat(val degrees: Int?, val warmth: Float, val note: String) {
    companion object {
        fun of(now: Double?, target: Double?, usual: Double): Heat {
            if (now == null) return Heat(null, 0f, "")
            val goal = target?.takeIf { it > 0 }
            val warmth = ((now - 25) / ((goal ?: usual) - 25).coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
            val note = when {
                target == null -> ""
                goal == null -> "Off"
                now < goal - 3 -> "Heating to ${goal.roundToInt()} °C"
                now > goal + 3 -> "Cooling to ${goal.roundToInt()} °C"
                else -> "Ready"
            }
            return Heat(now.roundToInt(), warmth, note)
        }
    }
}

internal const val AMS_LITE = "AMS lite"

/** Which AMS it is, from the last digit of its info. One that doesn't say is taken to be the usual one for the printer. */
internal fun amsKind(unit: AmsUnit, isOpenPrinter: Boolean): String = when (unit.info?.lastOrNull()?.digitToIntOrNull(16)) {
    1 -> "AMS"
    2 -> AMS_LITE
    3 -> "AMS 2 Pro"
    4 -> "AMS HT"
    else -> if (isOpenPrinter) AMS_LITE else "AMS"
}
