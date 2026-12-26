package com.dmballesteros.dmbhandy.ui.printer

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatMinutesTest {
    @Test
    fun `hours appear from 60 minutes on`() =
        assertEquals(listOf("0 min", "59 min", "1 h 0 min", "1 h 35 min"), listOf(0, 59, 60, 95).map(::formatMinutes))
}
