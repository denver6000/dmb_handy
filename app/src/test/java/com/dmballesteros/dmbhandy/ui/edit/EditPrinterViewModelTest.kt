package com.dmballesteros.dmbhandy.ui.edit

import com.dmballesteros.dmbhandy.data.profile.AccessCodeResult
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.data.profile.ProfileField
import com.dmballesteros.dmbhandy.data.profile.SaveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.GeneralSecurityException

private const val SERIAL = "01P00A000000000"

@OptIn(ExperimentalCoroutinesApi::class)
class EditPrinterViewModelTest {
    private val repository = FakeRepository()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun addForm() = EditPrinterViewModel(repository)

    private fun editForm(field: ProfileField, id: Long = 1) = EditPrinterViewModel(repository).apply { edit(id, field) }

    private fun EditPrinterViewModel.fillIn() {
        onFieldChange(ProfileField.Name, "Garage ")
        onFieldChange(ProfileField.Host, " 10.0.0.5 ")
        onFieldChange(ProfileField.Serial, "$SERIAL ")
        onFieldChange(ProfileField.AccessCode, "12345678 ")
    }

    @Test
    fun `an empty form shows every error and saves nothing`() {
        val form = addForm().apply { save() }

        assertEquals(ProfileField.entries.toSet(), form.state.value.invalidFields)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `changing a field clears only its own error`() {
        val form = addForm().apply { save() }

        form.onFieldChange(ProfileField.Name, "G")

        assertEquals(ProfileField.entries.toSet() - ProfileField.Name, form.state.value.invalidFields)
    }

    @Test
    fun `adding trims the values, saves and finishes`() {
        val form = addForm().apply { fillIn(); save() }

        assertEquals(listOf("add Garage 10.0.0.5 $SERIAL 12345678"), repository.calls)
        assertTrue(form.state.value.isDone)
    }

    @Test
    fun `a duplicate serial keeps the form open until the serial changes`() {
        repository.result = SaveResult.SerialAlreadySaved
        val form = addForm().apply { fillIn(); save() }

        assertTrue(form.state.value.serialAlreadySaved)
        assertFalse(form.state.value.isDone)

        form.onFieldChange(ProfileField.Serial, "01P00B000000000")
        assertFalse(form.state.value.serialAlreadySaved)
    }

    @Test
    fun `editing loads the profile without its code, and a blank code is sent as null`() {
        val form = editForm(ProfileField.Host)
        assertEquals("Saved", form.state.value.name)
        assertEquals("", form.state.value.accessCode)

        form.onFieldChange(ProfileField.Host, "10.0.0.9")
        form.save()

        assertEquals(listOf("update 1 Saved 10.0.0.9 $SERIAL null"), repository.calls)
        assertTrue(form.state.value.isDone && form.state.value.needsReconnect)
    }

    @Test
    fun `a new name or the same address leaves the connection alone`() {
        for ((field, value) in listOf(ProfileField.Name to "Office", ProfileField.Host to " 10.0.0.5")) {
            val form = editForm(field).apply { onFieldChange(field, value); save() }
            assertTrue(form.state.value.isDone)
            assertFalse(form.state.value.needsReconnect)
        }
        assertEquals("update 1 Office 10.0.0.5 $SERIAL null", repository.calls.first())
    }

    @Test
    fun `editing can replace the code`() {
        val form = editForm(ProfileField.AccessCode).apply { save() }
        assertEquals(setOf(ProfileField.AccessCode), form.state.value.invalidFields)
        assertTrue(repository.calls.isEmpty())

        form.onFieldChange(ProfileField.AccessCode, "87654321")
        form.save()

        assertEquals(listOf("update 1 Saved 10.0.0.5 $SERIAL 87654321"), repository.calls)
        assertTrue(form.state.value.needsReconnect)
        assertEquals("", form.state.value.accessCode)
    }

    @Test
    fun `a printer that is gone can't be edited`() = assertEquals(null, editForm(ProfileField.Name, id = 99).state.value.editingId)

    @Test
    fun `an encryption failure is shown and can be retried`() {
        repository.failure = GeneralSecurityException()
        val form = addForm().apply { fillIn(); save() }
        assertTrue(form.state.value.encryptionFailed)

        repository.failure = null
        form.save()
        assertTrue(form.state.value.isDone)
    }

    @Test
    fun `the questions come one at a time, and the last one saves`() {
        val form = addForm()
        fun answer(field: ProfileField, value: String) {
            assertEquals(field, form.state.value.step)
            form.next() // nothing filled in yet, so it stays
            assertEquals(setOf(field), form.state.value.invalidFields)
            form.onFieldChange(field, value)
            form.next()
        }
        answer(ProfileField.Serial, "01p00b000000000")
        answer(ProfileField.Host, "10.0.0.7")
        answer(ProfileField.AccessCode, "12345678")
        assertEquals("My P1S", form.state.value.name)
        assertTrue(repository.calls.isEmpty())

        form.next()
        assertEquals(listOf("add My P1S 10.0.0.7 01P00B000000000 12345678"), repository.calls)
        assertTrue(form.state.value.isDone)
    }

    @Test
    fun `a serial that is already saved is refused at the first question`() {
        val form = addForm().apply { onFieldChange(ProfileField.Serial, SERIAL.lowercase()); next() }

        assertTrue(form.state.value.serialAlreadySaved)
        assertEquals(ProfileField.Serial, form.state.value.step)
    }

    @Test
    fun `going back keeps the answers, and starting again forgets them`() {
        val form = addForm().apply { onFieldChange(ProfileField.Serial, "01P00B000000000"); next(); onFieldChange(ProfileField.Host, "10.0.0.7") }

        assertTrue(form.back())
        assertFalse(form.back())
        assertEquals("10.0.0.7", form.state.value.host)

        form.reset()
        assertEquals(EditPrinterUiState(), form.state.value)
    }

    @Test
    fun `printing the state does not reveal the code`() {
        val form = addForm().apply { fillIn() }
        assertFalse("12345678" in form.state.value.toString())
    }
}

private class FakeRepository : PrinterProfileRepository {
    val calls = mutableListOf<String>()
    var result = SaveResult.Saved
    var failure: Exception? = null
    private val saved = PrinterProfile(1, "Saved", "10.0.0.5", SERIAL)

    override val profiles = flowOf(listOf(saved))
    override suspend fun get(id: Long) = saved.takeIf { it.id == id }

    override suspend fun add(name: String, host: String, serial: String, accessCode: String) =
        record("add $name $host $serial $accessCode")

    override suspend fun update(profile: PrinterProfile, newAccessCode: String?) =
        record("update ${profile.id} ${profile.name} ${profile.host} ${profile.serial} $newAccessCode")

    override suspend fun delete(id: Long) = Unit
    override suspend fun accessCode(id: Long) = AccessCodeResult.MustReenter

    private fun record(call: String): SaveResult {
        failure?.let { throw it }
        calls += call
        return result
    }
}
