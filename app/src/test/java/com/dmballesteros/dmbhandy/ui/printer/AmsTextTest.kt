package com.dmballesteros.dmbhandy.ui.printer

import com.dmballesteros.dmbhandy.data.printer.AmsUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmsTextTest {
    @Test
    fun `5 is the driest humidity level`() {
        assertEquals("Very dry (A)", humidityText(5))
        assertEquals("Wet (E), check the desiccant", humidityText(1))
        for (level in listOf(null, 0, 6)) assertNull(humidityText(level))
    }

    @Test
    fun `units are numbered only when there are several`() {
        val one = AmsUnit(0)
        val single = AmsUnit(128)
        assertEquals("AMS", unitName(one, listOf(one)))
        assertEquals("AMS 2", unitName(single, listOf(one, single)))
    }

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
