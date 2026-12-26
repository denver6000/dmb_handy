package com.dmballesteros.dmbhandy.data.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileValidatorTest {
    private fun check(
        name: String = "Garage P1S",
        host: String = "192.168.1.50",
        serial: String = "01P00A000000000",
        accessCode: String = "12345678",
        isEditing: Boolean = false,
    ) = findInvalidFields(name, host, serial, accessCode, isEditing)

    private fun assertHosts(expected: Set<ProfileField>, vararg hosts: String) =
        hosts.forEach { assertEquals("host '$it'", expected, check(host = it)) }

    @Test
    fun `a correct profile has no invalid fields`() = assertEquals(emptySet<ProfileField>(), check())

    @Test
    fun `accepts addresses and host names`() = assertHosts(
        emptySet(),
        "192.168.1.20", "0.0.0.0", "255.255.255.255", "printer", "printer.local", "my-p1s.lan", "3dprinter",
    )

    @Test
    fun `rejects malformed hosts`() = assertHosts(
        setOf(ProfileField.Host),
        "", " ", "10.66.0.999", "10.66.0", "10.66.0.1.5", "10.66.0.1.", "10..0.1", "010.1.1.1",
        "http://192.168.1.20", "192.168.1.20:8883", "192.168.1.20 ", "my printer",
        "-printer", "printer-", "printer..local", "printer.",
    )

    @Test
    fun `serial must be 15 letters or digits`() {
        listOf("01p00a000000000", "012345678901234").forEach {
            assertEquals(it, emptySet<ProfileField>(), check(serial = it))
        }
        listOf("", "01P00A00000000", "01P00A0000000000", "01P00A-00000000", "01P00A 00000000", "01P00É000000000").forEach {
            assertEquals(it, setOf(ProfileField.Serial), check(serial = it))
        }
    }

    @Test
    fun `access code must be 8 characters`() {
        listOf("", "        ", "1234567", "1234567890").forEach {
            assertEquals("'$it'", setOf(ProfileField.AccessCode), check(accessCode = it))
        }
    }

    @Test
    fun `when editing the access code may be blank but not the wrong length`() {
        assertEquals(emptySet<ProfileField>(), check(accessCode = "", isEditing = true))
        assertEquals(setOf(ProfileField.AccessCode), check(accessCode = "1234567", isEditing = true))
    }

    @Test
    fun `reports every invalid field at once`() =
        assertEquals(ProfileField.entries.toSet(), check(" ", "", "", ""))
}
