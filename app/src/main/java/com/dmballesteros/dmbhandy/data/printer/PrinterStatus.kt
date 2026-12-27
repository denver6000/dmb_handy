package com.dmballesteros.dmbhandy.data.printer

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

private val PRINTING = setOf("RUNNING", "PAUSE")

/**
 * What we know about the printer. It is also used for a single update, which holds only the fields
 * that changed. In both, null means "the printer didn't say", not zero.
 */
@Serializable
data class PrinterStatus(
    /** In °C. */
    @SerialName("nozzle_temper") val nozzleTemp: Double? = null,
    /** In °C. */
    @SerialName("bed_temper") val bedTemp: Double? = null,
    /** 0 to 100. */
    @SerialName("mc_percent") val progress: Int? = null,
    /** Assumed to be minutes. Not checked on the real printer yet. */
    @SerialName("mc_remaining_time") val remainingMinutes: Int? = null,
    /** The layer being printed, from 1. */
    @SerialName("layer_num") val layer: Int? = null,
    @SerialName("total_layer_num") val totalLayers: Int? = null,
    /** Such as RUNNING, PAUSE, FINISH or IDLE. */
    @SerialName("gcode_state") val printState: String? = null,
    @SerialName("gcode_file") val gcodeFile: String? = null,
    @SerialName("subtask_name") val printName: String? = null,
    /** What the nozzle and bed are heating to, in °C. 0 is off. The names come from community docs. */
    @SerialName("nozzle_target_temper") val nozzleTarget: Double? = null,
    @SerialName("bed_target_temper") val bedTarget: Double? = null,
    // parseStatus reads these by themselves, so that a problem in them can't hide the rest.
    @Transient val ams: AmsStatus? = null,
    @Transient val outsideSpool: AmsSlot? = null,
    /** The light inside the printer. */
    @Transient val isLightOn: Boolean? = null,
) {
    /** Also while the printer still prepares, when there is no [job] yet. */
    val canStop: Boolean get() = printState in PRINTING || printState == "PREPARE"

    /** Null unless something is printing. While the printer still prepares, its file may not be there yet. */
    val job: PrintJob?
        get() = if (printState in PRINTING && !(gcodeFile.isNullOrBlank() && printName.isNullOrBlank())) {
            PrintJob(gcodeFile.orEmpty(), printName.orEmpty())
        } else {
            null
        }

    /**
     * Combines what we already know (this) with an [update] from the printer:
     *
     *     this:    nozzle 210, bed 60
     *     update:  nozzle null, bed 61
     *     result:  nozzle 210, bed 61
     */
    fun mergedWith(update: PrinterStatus): PrinterStatus {
        val newStatus = PrinterStatus(
            nozzleTemp = update.nozzleTemp ?: this.nozzleTemp,
            bedTemp = update.bedTemp ?: this.bedTemp,
            progress = update.progress ?: this.progress,
            remainingMinutes = update.remainingMinutes ?: this.remainingMinutes,
            layer = update.layer ?: this.layer,
            totalLayers = update.totalLayers ?: this.totalLayers,
            printState = update.printState ?: this.printState,
            gcodeFile = update.gcodeFile ?: this.gcodeFile,
            printName = update.printName ?: this.printName,
            nozzleTarget = update.nozzleTarget ?: this.nozzleTarget,
            bedTarget = update.bedTarget ?: this.bedTarget,
            ams = update.ams?.let { this.ams?.mergedWith(it) ?: it } ?: this.ams,
            outsideSpool = update.outsideSpool?.let { this.outsideSpool?.mergedWith(it) ?: it } ?: this.outsideSpool,
            isLightOn = update.isLightOn ?: this.isLightOn,
        )
        return newStatus
    }
}
