package com.dmballesteros.dmbhandy.data.printer

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The outside of a report: {"print": { the status fields }}. */
@Serializable
private data class StatusReport(val print: PrinterStatus? = null)

// A full report had 63 fields under "print", and we use a few of them.
private val json = Json { ignoreUnknownKeys = true }

/**
 * Reads the JSON of one report. Null if it has no status in it: the printer sends other messages on
 * the same topic, and one we can't read shouldn't end the connection.
 */
fun parseStatus(payload: ByteArray): PrinterStatus? = try {
    json.decodeFromString<StatusReport>(payload.decodeToString()).print
} catch (_: SerializationException) {
    null
}
