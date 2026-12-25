package com.dmballesteros.dmbhandy.data.profile

import com.dmballesteros.dmbhandy.data.security.Encrypter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import javax.inject.Inject

private const val NOT_INSERTED = -1L

class RoomPrinterProfileRepository @Inject constructor(
    private val dao: ProfileDao,
    private val encrypter: Encrypter,
) : PrinterProfileRepository {

    override val profiles: Flow<List<PrinterProfile>> =
        dao.observeAll().map { rows -> rows.map { it.toProfile() } }

    override suspend fun get(id: Long): PrinterProfile? = dao.findById(id)?.toProfile()

    override suspend fun add(
        name: String,
        host: String,
        serial: String,
        accessCode: String,
    ): SaveResult {
        val row = PrinterProfileEntity(
            name = name.trim(),
            host = host.trim(),
            serial = normalizeSerial(serial),
            encryptedAccessCode = encrypt(accessCode),
        )
        return if (dao.insert(row) == NOT_INSERTED) SaveResult.SerialAlreadySaved else SaveResult.Saved
    }

    override suspend fun update(profile: PrinterProfile, newAccessCode: String?): SaveResult {
        // The screen only edits printers from the list, so a missing row is a bug, not a user error.
        val saved = dao.findById(profile.id) ?: error("No printer profile with id ${profile.id}")
        val row = PrinterProfileEntity(
            id = profile.id,
            name = profile.name.trim(),
            host = profile.host.trim(),
            serial = normalizeSerial(profile.serial),
            encryptedAccessCode = newAccessCode?.let { encrypt(it) } ?: saved.encryptedAccessCode,
        )
        return if (dao.update(row) == 0) SaveResult.SerialAlreadySaved else SaveResult.Saved
    }

    override suspend fun delete(id: Long) = dao.deleteById(id)

    override suspend fun accessCode(id: Long): AccessCodeResult {
        val row = dao.findById(id) ?: return AccessCodeResult.MustReenter
        return try {
            AccessCodeResult.Available(decrypt(row.encryptedAccessCode))
        } catch (_: GeneralSecurityException) {
            AccessCodeResult.MustReenter
        }
    }

    // Keystore can be slow, so keep it off the main thread. Room already does this for its own calls.
    private suspend fun encrypt(accessCode: String) =
        withContext(Dispatchers.IO) { encrypter.encrypt(accessCode) }

    private suspend fun decrypt(stored: ByteArray) =
        withContext(Dispatchers.IO) { encrypter.decrypt(stored) }
}

/** Uppercase, so the same printer can't be saved twice with different letter case. */
private fun normalizeSerial(serial: String) = serial.trim().uppercase()

private fun PrinterProfileEntity.toProfile() = PrinterProfile(id, name, host, serial)
