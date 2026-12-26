package com.dmballesteros.dmbhandy.data.printer

import org.junit.Assert.assertEquals
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters

/** Some of these fail until PrinterStatus.mergedWith is written. Work through them in order. */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PrinterStatusTest {
    private val known = PrinterStatus(nozzleTemp = 210.0, bedTemp = 60.0, progress = 42, remainingMinutes = 95)

    @Test
    fun `1 a new value replaces the old one`() =
        assertEquals(61.0, known.mergedWith(PrinterStatus(bedTemp = 61.0)).bedTemp)

    @Test
    fun `2 fields the update leaves out keep their old value`() =
        assertEquals(known.copy(bedTemp = 61.0), known.mergedWith(PrinterStatus(bedTemp = 61.0)))

    @Test
    fun `3 every field can be updated`() {
        val update = PrinterStatus(nozzleTemp = 1.0, bedTemp = 2.0, progress = 3, remainingMinutes = 4)
        assertEquals(update, known.mergedWith(update))
    }

    @Test
    fun `4 zero is a real value, not a missing one`() {
        val zeros = PrinterStatus(nozzleTemp = 0.0, bedTemp = 0.0, progress = 0, remainingMinutes = 0)
        assertEquals(zeros, known.mergedWith(zeros))
    }

    @Test
    fun `5 an empty update changes nothing`() =
        assertEquals(known, known.mergedWith(PrinterStatus()))
}
