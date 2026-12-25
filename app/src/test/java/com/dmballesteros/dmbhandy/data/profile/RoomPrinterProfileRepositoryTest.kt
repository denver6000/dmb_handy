package com.dmballesteros.dmbhandy.data.profile

import com.dmballesteros.dmbhandy.data.security.Encrypter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.GeneralSecurityException

private const val SERIAL_A = "01P00A000000000"
private const val SERIAL_B = "01P00B000000000"

class RoomPrinterProfileRepositoryTest {
    private val dao = FakeProfileDao()
    private val encrypter = FakeEncrypter()
    private val repository = RoomPrinterProfileRepository(dao, encrypter)

    private suspend fun add(name: String = "Garage", serial: String = SERIAL_A, code: String = "12345678") =
        repository.add(name, "10.0.0.5", serial, code)

    private suspend fun savedCode(id: Long) =
        (repository.accessCode(id) as? AccessCodeResult.Available)?.code

    @Test
    fun `add saves a cleaned-up profile`() = runBlocking {
        val result = repository.add(" Garage ", " 10.0.0.5 ", " 01p00a000000000 ", "12345678")

        assertEquals(SaveResult.Saved, result)
        assertEquals(listOf(PrinterProfile(1, "Garage", "10.0.0.5", SERIAL_A)), repository.profiles.first())
    }

    @Test
    fun `the saved row holds the encrypted code, and accessCode decrypts it`() = runBlocking {
        add(code = "12345678")

        assertEquals("encrypted:12345678", String(dao.findById(1)!!.encryptedAccessCode))
        assertEquals("12345678", savedCode(1))
    }

    @Test
    fun `add refuses a serial that is already saved, whatever its letter case`() = runBlocking {
        add(name = "First")

        assertEquals(SaveResult.SerialAlreadySaved, add(name = "Second", serial = SERIAL_A.lowercase()))
        assertEquals(listOf("First"), repository.profiles.first().map { it.name })
    }

    @Test
    fun `a code that cannot be decrypted must be entered again, and the profile stays`() = runBlocking {
        add()
        encrypter.keyIsLost = true

        assertEquals(AccessCodeResult.MustReenter, repository.accessCode(1))
        assertEquals("Garage", repository.get(1)?.name)
    }

    @Test
    fun `delete removes the profile`() = runBlocking {
        add()
        repository.delete(1)

        assertNull(repository.get(1))
        assertEquals(AccessCodeResult.MustReenter, repository.accessCode(1))
    }

    @Test
    fun `update without a new code keeps the saved one`() = runBlocking {
        add(code = "12345678")
        val changed = PrinterProfile(1, " Office ", " 10.0.0.9 ", SERIAL_A.lowercase())

        assertEquals(SaveResult.Saved, repository.update(changed, newAccessCode = null))
        assertEquals(PrinterProfile(1, "Office", "10.0.0.9", SERIAL_A), repository.get(1))
        assertEquals("12345678", savedCode(1))
    }

    @Test
    fun `update with a new code replaces the saved one`() = runBlocking {
        add(code = "12345678")

        repository.update(repository.get(1)!!, newAccessCode = "87654321")

        assertEquals("87654321", savedCode(1))
    }

    @Test
    fun `update refuses another printer's serial and changes nothing`() = runBlocking {
        add(name = "First", serial = SERIAL_A)
        add(name = "Second", serial = SERIAL_B)
        val second = repository.get(2)!!

        val result = repository.update(second.copy(name = "Renamed", serial = SERIAL_A), newAccessCode = null)

        assertEquals(SaveResult.SerialAlreadySaved, result)
        assertEquals(second, repository.get(2))
    }
}

private class FakeEncrypter : Encrypter {
    var keyIsLost = false

    override fun encrypt(plainText: String) = "encrypted:$plainText".toByteArray()

    override fun decrypt(stored: ByteArray): String {
        if (keyIsLost) throw GeneralSecurityException("Wrong key")
        return String(stored).removePrefix("encrypted:")
    }
}

/** Keeps rows in memory and follows the same unique serial rule as the real table. */
private class FakeProfileDao : ProfileDao {
    private val rows = MutableStateFlow(emptyList<PrinterProfileEntity>())
    private var nextId = 1L

    override fun observeAll() = rows

    override suspend fun findById(id: Long) = rows.value.find { it.id == id }

    override suspend fun insert(profile: PrinterProfileEntity): Long {
        if (rows.value.any { it.serial == profile.serial }) return -1
        val id = nextId++
        rows.value += with(profile) { PrinterProfileEntity(id, name, host, serial, encryptedAccessCode) }
        return id
    }

    override suspend fun update(profile: PrinterProfileEntity): Int {
        if (rows.value.none { it.id == profile.id }) return 0
        if (rows.value.any { it.serial == profile.serial && it.id != profile.id }) return 0
        rows.value = rows.value.map { if (it.id == profile.id) profile else it }
        return 1
    }

    override suspend fun deleteById(id: Long) {
        rows.value = rows.value.filterNot { it.id == id }
    }
}
