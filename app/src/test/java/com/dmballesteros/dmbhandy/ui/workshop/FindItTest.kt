package com.dmballesteros.dmbhandy.ui.workshop

import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.profile.ProfileField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FindItTest {
    @Test
    fun `every detail of the printer has a picture`() {
        for (screen in PrinterScreen.entries) for (field in ProfileField.entries) {
            val help = findIt(field, screen)
            if (field == ProfileField.Name) assertNull(help) else assertNotNull("$field on $screen", help)
        }
    }

    @Test
    fun `the example serial belongs to the printer in the picture`() {
        for (screen in PrinterScreen.entries) {
            assertEquals(screen, PrinterScreen.of(PrinterModel.fromSerial(screen.exampleSerial)))
        }
        assertNull(PrinterScreen.of(PrinterModel.H2D))
        assertNull(PrinterScreen.of(null))
    }
}
