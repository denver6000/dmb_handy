package com.dmballesteros.dmbhandy.data.printer

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** The outside of a report: {"print": { the status fields }}. */
@Serializable
private data class StatusReport(val print: JsonObject? = null)

// A full report had 63 fields under "print", and we use a few of them.
private val json = Json { ignoreUnknownKeys = true }

/**
 * Reads the JSON of one report. Null if it has no status in it: the printer sends other messages on
 * the same topic, and one we can't read shouldn't end the connection.
 *
 * JSON that is cut off can throw a plain IllegalArgumentException, not only its SerializationException kind.
 */
fun parseStatus(payload: ByteArray): PrinterStatus? = try {
    json.decodeFromString<StatusReport>(payload.decodeToString()).print?.let { print ->
        json.decodeFromJsonElement<PrinterStatus>(print).copy(
            ams = print.readOrNull("ams"),
            outsideSpool = print.readOrNull("vt_tray"),
        )
    }
} catch (_: IllegalArgumentException) {
    null
}

/** Null if the field is missing or isn't what we expect. */
private inline fun <reified T> JsonObject.readOrNull(name: String): T? = try {
    get(name)?.let { json.decodeFromJsonElement<T?>(it) }
} catch (_: IllegalArgumentException) {
    null
}
