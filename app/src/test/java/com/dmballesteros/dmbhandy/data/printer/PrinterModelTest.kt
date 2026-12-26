package com.dmballesteros.dmbhandy.data.printer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrinterModelTest {
    @Test
    fun `the start of the serial gives the model`() {
        val examples = mapOf(
            "01P00A000000000" to PrinterModel.P1S,
            "01S00A000000000" to PrinterModel.P1P,
            "03900A000000000" to PrinterModel.A1,
            "03000A000000000" to PrinterModel.A1Mini,
            "00M00A000000000" to PrinterModel.X1C,
            "09400A000000000" to PrinterModel.H2D,
        )
        assertEquals(examples, examples.mapValues { (serial, _) -> PrinterModel.fromSerial(serial) })
    }

    @Test
    fun `it is recognised while the serial is still being typed`() {
        assertNull(PrinterModel.fromSerial(""))
        assertNull(PrinterModel.fromSerial("01"))
        assertEquals(PrinterModel.P1S, PrinterModel.fromSerial("01P"))
        assertEquals(PrinterModel.P1S, PrinterModel.fromSerial(" 01p00a"))
    }

    @Test
    fun `an unknown serial has no model`() {
        assertNull(PrinterModel.fromSerial("99Z00A000000000"))
        assertNull(PrinterModel.fromSerial("X01P0A000000000")) // only the start counts
    }

    @Test
    fun `no two models share a serial prefix`() {
        val prefixes = PrinterModel.entries.map { it.serialPrefix }
        assertEquals(prefixes.distinct(), prefixes)
    }

    @Test
    fun `the first release fully supports the P1 and A1 printers`() {
        val full = PrinterModel.entries.filter { it.support == Support.Full }
        assertEquals(listOf(PrinterModel.P1P, PrinterModel.P1S, PrinterModel.A1, PrinterModel.A1Mini), full)
    }
}
