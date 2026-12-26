package com.dmballesteros.dmbhandy.data.printer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrintJobTest {
    @Test
    fun `the file named by the printer is tried first`() {
        assertEquals(
            listOf("/My boat.gcode.3mf", "/cache/My boat.gcode.3mf", "/My boat.3mf", "/cache/My boat.3mf"),
            PrintJob("My boat.gcode.3mf", "My boat").possiblePaths(),
        )
        assertEquals("/sub/a.3mf", PrintJob("/sub/a.3mf", "").possiblePaths().first())
    }

    @Test
    fun `a file in the printer's memory is looked up by the print's name`() {
        val job = PrintJob("/data/Metadata/plate_2.gcode", "Boat")
        assertEquals(listOf("/Boat.gcode.3mf", "/cache/Boat.gcode.3mf", "/Boat.3mf", "/cache/Boat.3mf"), job.possiblePaths())
        assertEquals(2, job.plate)
        assertEquals("Boat", job.title)
    }

    @Test
    fun `without usable names there is nothing to try`() {
        assertEquals(emptyList<String>(), PrintJob("/data/Metadata/plate_1.gcode", "").possiblePaths())
        assertNull(PrintJob("a.gcode.3mf", "").plate)
        assertEquals("a", PrintJob("a.gcode.3mf", "").title)
    }

    @Test
    fun `a job is only there while something prints`() {
        fun status(state: String?) = PrinterStatus(printState = state, gcodeFile = "a.gcode.3mf", printName = "a")
        assertEquals(PrintJob("a.gcode.3mf", "a"), status("RUNNING").job)
        assertEquals(PrintJob("a.gcode.3mf", "a"), status("PAUSE").job)
        for (state in listOf("IDLE", "FINISH", "FAILED", "PREPARE", null)) assertNull(state, status(state).job)
        assertNull(PrinterStatus(printState = "RUNNING").job)
    }
}
