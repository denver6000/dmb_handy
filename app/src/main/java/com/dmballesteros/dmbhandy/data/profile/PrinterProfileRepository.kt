package com.dmballesteros.dmbhandy.data.profile

import kotlinx.coroutines.flow.Flow

interface PrinterProfileRepository {
    val profiles: Flow<List<PrinterProfile>>

    suspend fun get(id: Long): PrinterProfile?

    suspend fun add(name: String, host: String, serial: String, accessCode: String): SaveResult

    /** A null [newAccessCode] keeps the saved one. */
    suspend fun update(profile: PrinterProfile, newAccessCode: String?): SaveResult

    suspend fun delete(id: Long)

    /** Decrypts the code. Call this only when connecting. */
    suspend fun accessCode(id: Long): AccessCodeResult
}

enum class SaveResult { Saved, SerialAlreadySaved }

sealed interface AccessCodeResult {
    /** Not a data class, so the code can't end up in a log through toString(). */
    class Available(val code: String) : AccessCodeResult

    /** The saved code can't be decrypted, for example after moving to a new phone. */
    data object MustReenter : AccessCodeResult
}
