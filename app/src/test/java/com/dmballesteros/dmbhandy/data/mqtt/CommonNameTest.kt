package com.dmballesteros.dmbhandy.data.mqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SERIAL = "01P00A000000000"

class CommonNameTest {
    @Test
    fun `the name is found wherever it is`() {
        assertEquals(SERIAL, commonName("CN=$SERIAL"))
        assertEquals(SERIAL, commonName("O=BBL,CN=$SERIAL,C=CN"))
        assertEquals(SERIAL, commonName("O=BBL+CN=$SERIAL"))
    }

    @Test
    fun `a missing or repeated name gives nothing`() {
        assertNull(commonName("O=BBL"))
        assertNull(commonName("CN=$SERIAL,CN=other"))
    }

    @Test
    fun `a serial hidden inside another field is ignored`() {
        assertNull(commonName("""O=x\,CN=$SERIAL"""))
        assertEquals("other", commonName("""O=x\,CN=$SERIAL,CN=other"""))
    }
}
