package com.dmballesteros.dmbhandy.data.printer

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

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
    // parseStatus reads these two by themselves, so that a problem in them can't hide the rest.
    @Transient val ams: AmsStatus? = null,
    @Transient val outsideSpool: AmsSlot? = null,
) {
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
            ams = update.ams?.let { this.ams?.mergedWith(it) ?: it } ?: this.ams,
            outsideSpool = update.outsideSpool?.let { this.outsideSpool?.mergedWith(it) ?: it } ?: this.outsideSpool,
        )
        return newStatus
    }
}
