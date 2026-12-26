package com.dmballesteros.dmbhandy.ui.workshop

import com.dmballesteros.dmbhandy.data.printer.AmsSlot
import com.dmballesteros.dmbhandy.data.printer.AmsStatus
import com.dmballesteros.dmbhandy.data.printer.AmsUnit
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.ui.printer.ConnectionStatus
import com.dmballesteros.dmbhandy.ui.printer.PrinterUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrinterPageTest {
    private fun page(status: PrinterStatus?, model: PrinterModel? = PrinterModel.P1S, problem: String? = null) =
        PrinterPage(1, "Home", model, PrinterUiState(status = ConnectionStatus.Connecting, printer = status, problem = problem))

    private val printing = PrinterStatus(progress = 42, remainingMinutes = 95, printState = "RUNNING", gcodeFile = "Boat.gcode.3mf")

    @Test
    fun `the room shows what each printer is doing`() {
        assertEquals("Boat" to "42%", page(printing).let { it.shortStatus to it.shortPercent })
        assertNull(page(printing.copy(printState = "FINISH")).shortPercent)
        assertEquals("Printing Boat", page(printing).longStatus)
        assertEquals("1 h 35 min", page(printing).timeLeft)
        val words = mapOf("PAUSE" to "Paused", "FINISH" to "Finished", "FAILED" to "Stopped", "PREPARE" to "Preparing", "IDLE" to "Ready", null to "Ready")
        for ((state, word) in words) assertEquals(word, page(printing.copy(printState = state)).longStatus)
        assertEquals("Connecting…", page(null).shortStatus)
        assertEquals("Can’t connect", page(null, problem = "no").shortStatus)
    }

    @Test
    fun `the nozzle only moves while printing`() {
        assertTrue(page(printing).look(null).isMoving)
        for (state in listOf("PAUSE", "FINISH")) assertFalse(page(printing.copy(printState = state)).look(null).isMoving)
        assertEquals(7, page(printing.copy(layer = 3)).look(shownLayer = 7).layer)
    }

    @Test
    fun `the panel shows the AMS that is in use`() {
        val first = AmsUnit(0, humidity = 5, slots = listOf(AmsSlot(0, "PLA", "FFFFFFFF")))
        val second = AmsUnit(1, humidity = 2, temperature = 30.0, slots = listOf(AmsSlot(0, "PLA", "000000FF"), AmsSlot(1), AmsSlot(2, "PETG", "FF0000FF")))
        val both = page(printing.copy(ams = AmsStatus(listOf(first, second), trayNow = 6)))
        assertEquals("Slot 3 in use", both.inUse)
        assertEquals("Red PETG", both.filament)
        assertEquals(0xFFFF0000.toInt(), both.color)
        assertEquals(listOf("PLA", null, "PETG"), both.spools.map { it.type })
        assertNull(both.spools[1].color)
        assertEquals(5, page(printing.copy(ams = AmsStatus(listOf(first, second), trayNow = 255))).humidity)
    }

    @Test
    fun `the outside spool is used without an AMS`() {
        val page = page(printing.copy(ams = AmsStatus(emptyList(), trayNow = 254), outsideSpool = AmsSlot(254, "PLA", "00AE42FF")))
        assertFalse(page.hasAms)
        assertNull(page.look(null).ams)
        assertEquals("Green PLA", page.filament)
    }

    @Test
    fun `the kind of AMS comes from its info, then from the printer`() {
        assertEquals("AMS 2 Pro", amsKind(AmsUnit(0, info = "10001003"), isOpenPrinter = false))
        assertEquals("AMS", amsKind(AmsUnit(0, info = "1001"), isOpenPrinter = true))
        assertEquals("AMS lite", amsKind(AmsUnit(0), isOpenPrinter = true))
        assertEquals("AMS", amsKind(AmsUnit(0, info = "x"), isOpenPrinter = false))
        val lite = page(printing.copy(ams = AmsStatus(listOf(AmsUnit(0, humidity = 5, temperature = 20.0)))), PrinterModel.A1)
        assertNull(lite.humidity) // an AMS lite is open, so it has nothing to measure
        assertNull(lite.amsTemperature)
    }

    @Test
    fun `temperatures say whether they are ready`() {
        fun note(now: Double, target: Double?) = Heat.of(now, target, usual = 220.0).note
        assertEquals(listOf("Ready", "Heating to 220 °C", "Cooling to 150 °C", "Off", ""), listOf(note(218.0, 220.0), note(80.0, 220.0), note(200.0, 150.0), note(200.0, 0.0), note(200.0, null)))
        assertEquals(1f, Heat.of(220.0, 220.0, 220.0).warmth, 0f)
        assertEquals(0f, Heat.of(20.0, 0.0, 220.0).warmth, 0f)
        assertEquals(Heat(null, 0f, ""), Heat.of(null, 220.0, 220.0))
    }
}
