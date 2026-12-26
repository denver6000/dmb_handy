package com.dmballesteros.dmbhandy.ui.printer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmsTextTest {
    @Test
    fun `colours move from RRGGBBAA to AARRGGBB`() {
        assertEquals(0xFF6F5034.toInt(), argbOf("6F5034FF"))
        assertEquals(0x00000000, argbOf("00000000"))
        for (text in listOf(null, "", "6F5034", "GGGGGGGG", "-1234567")) assertNull(text, argbOf(text))
    }

    @Test
    fun `colours get a simple name`() {
        val names = mapOf(
            "FFFFFFFF" to "White", "000000FF" to "Black", "6F5034FF" to "Brown", "F5547CFF" to "Pink",
            "808080FF" to "Grey", "FF0000FF" to "Red", "FF9016FF" to "Orange", "FEC600FF" to "Yellow",
            "00AE42FF" to "Green", "0086D6FF" to "Blue", "5E43B7FF" to "Purple", "00FFFFFF" to "Cyan", "00000000" to "Clear",
        )
        assertEquals(names, names.mapValues { (hex, _) -> colorName(argbOf(hex)!!) })
    }
}
