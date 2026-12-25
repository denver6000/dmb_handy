package com.dmballesteros.dmbhandy.data.profile

import com.dmballesteros.dmbhandy.data.security.SecretCipher
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class RoomPrinterProfileRepository @Inject constructor(
    private val dao: ProfileDao,
    private val cipher: SecretCipher,
) : PrinterProfileRepository {

    override val profiles: Flow<List<PrinterProfile>>
        get() = TODO("Map the rows from dao.observeAll() to PrinterProfile")

    override suspend fun get(id: Long): PrinterProfile? =
        TODO("Find the row and map it to PrinterProfile")

    override suspend fun add(
        name: String,
        host: String,
        serial: String,
        accessCode: String,
    ): SaveResult = TODO("Encrypt the code, insert the row, and report a duplicate serial")

    override suspend fun update(profile: PrinterProfile, newAccessCode: String?): SaveResult =
        TODO("Keep the encrypted code when newAccessCode is null, otherwise encrypt the new one")

    override suspend fun delete(id: Long): Unit = TODO("Delete the row")

    override suspend fun accessCode(id: Long): AccessCodeResult =
        TODO("Decrypt the code, or return MustReenter when that fails")
}
