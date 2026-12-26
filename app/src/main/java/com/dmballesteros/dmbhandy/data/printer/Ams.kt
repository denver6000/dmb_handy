package com.dmballesteros.dmbhandy.data.printer

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer

private const val SLOTS_PER_UNIT = 4
private const val OUTSIDE_SPOOL = 254
private const val NOTHING_LOADED = 255

// Single-slot units are numbered from 128, and tray_now is then the unit's own number. From community code.
private const val FIRST_SINGLE_SLOT_UNIT = 128

/** The AMS units and which spool is in use. Like [PrinterStatus], null means "the printer didn't say". */
@Serializable
data class AmsStatus(
    /** Empty when there is no AMS. */
    @SerialName("ams") val units: List<AmsUnit>? = null,
    @SerialName("tray_now") val trayNow: Int? = null,
) {
    val isOutsideSpoolActive get() = trayNow == OUTSIDE_SPOOL

    fun isActive(unit: AmsUnit, slot: AmsSlot): Boolean = when {
        trayNow == null || trayNow == OUTSIDE_SPOOL || trayNow == NOTHING_LOADED -> false
        unit.id >= FIRST_SINGLE_SLOT_UNIT -> trayNow == unit.id
        else -> trayNow == unit.id * SLOTS_PER_UNIT + slot.id
    }

    fun mergedWith(update: AmsStatus) = AmsStatus(
        units = when {
            update.units == null -> units
            update.units.isEmpty() -> emptyList() // the AMS was removed
            else -> units.orEmpty().mergedById(update.units, AmsUnit::id, AmsUnit::mergedWith)
        },
        trayNow = update.trayNow ?: trayNow,
    )
}

@Serializable
data class AmsUnit(
    /** Counts from 0. */
    val id: Int,
    /** A level, not a percentage: 5 is driest, 1 is most humid. */
    val humidity: Int? = null,
    /** The air inside, in °C. */
    @SerialName("temp") val temperature: Double? = null,
    @SerialName("tray") val slots: List<@Serializable(with = AmsSlotSerializer::class) AmsSlot>? = null,
    /** Its last digit is the kind of AMS, in hexadecimal. From Bambu Studio's source. */
    val info: String? = null,
) {
    fun mergedWith(update: AmsUnit) = AmsUnit(
        id = id,
        humidity = update.humidity ?: humidity,
        temperature = update.temperature ?: temperature,
        info = update.info ?: info,
        slots = if (update.slots == null) slots else slots.orEmpty().mergedById(update.slots, AmsSlot::id, AmsSlot::mergedWith),
    )
}

/** One place for a spool. The outside spool has the same shape. */
@Serializable
data class AmsSlot(
    /** Counts from 0 within its unit. */
    val id: Int,
    /** Such as "PLA". Blank when the slot is empty or has no filament set. */
    @SerialName("tray_type") val type: String? = null,
    /** RRGGBBAA, in hexadecimal. */
    @SerialName("tray_color") val color: String? = null,
) {
    val hasFilament get() = !type.isNullOrBlank()

    fun mergedWith(update: AmsSlot) = AmsSlot(id, type = update.type ?: type, color = update.color ?: color)
}

/**
 * An empty slot is sent as just its number: {"id":"0"}. Without this it would look like an update in
 * which nothing changed, and a removed spool would stay on screen.
 */
internal object AmsSlotSerializer : JsonTransformingSerializer<AmsSlot>(AmsSlot.serializer()) {
    private val emptySlotKeys = setOf("id", "state")

    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonObject && emptySlotKeys.containsAll(element.keys)) {
            JsonObject(element + mapOf("tray_type" to JsonPrimitive(""), "tray_color" to JsonPrimitive("")))
        } else {
            element
        }
}

/** Updates the items that are in [updates], keeps the others, and adds new ones. */
private fun <T> List<T>.mergedById(updates: List<T>, id: (T) -> Int, merge: (T, T) -> T): List<T> {
    val merged = associateBy(id).toMutableMap()
    for (update in updates) {
        val known = merged[id(update)]
        merged[id(update)] = if (known == null) update else merge(known, update)
    }
    return merged.values.sortedBy(id)
}
