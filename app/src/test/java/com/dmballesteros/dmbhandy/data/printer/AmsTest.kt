package com.dmballesteros.dmbhandy.data.printer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmsTest {
    /** The values a real P1S sent, in the shape the community docs describe. Numbers arrive as text. */
    private val full = """{"print":{"bed_temper":90.0,"ams":{"ams":[{"id":"0","humidity":"5","temp":"45.8","tray":[
        {"id":"0","tray_type":"ABS-S","tray_color":"FFFFFFFF","remain":-1,"cols":["FFFFFFFF"]},
        {"id":"1","tray_type":"ABS","tray_color":"000000FF","remain":-1},
        {"id":"2","tray_type":"PLA","tray_color":"6F5034FF","remain":-1},
        {"id":"3","tray_type":"PLA","tray_color":"F5547CFF","remain":-1}]}],
        "ams_exist_bits":"1","tray_now":"1"},"vt_tray":{"id":"254","tray_type":"","tray_color":"00000000"}}}"""

    private fun parse(json: String) = parseStatus(json.toByteArray())!!
    private fun afterUpdate(json: String) = parse(full).mergedWith(parse(json))
    private val PrinterStatus.unit get() = ams!!.units!!.single()
    private fun activeSlots(ams: AmsStatus) =
        ams.units.orEmpty().flatMap { unit -> unit.slots.orEmpty().filter { ams.isActive(unit, it) }.map { unit.id to it.id } }

    @Test
    fun `a full report gives the slots, climate and active spool`() {
        val status = parse(full)
        val slots = listOf(
            AmsSlot(0, "ABS-S", "FFFFFFFF"),
            AmsSlot(1, "ABS", "000000FF"),
            AmsSlot(2, "PLA", "6F5034FF"),
            AmsSlot(3, "PLA", "F5547CFF"),
        )
        assertEquals(AmsStatus(listOf(AmsUnit(0, 5, 45.8, slots)), trayNow = 1), status.ams)
        assertEquals(listOf(0 to 1), activeSlots(status.ams!!))
        assertFalse(status.outsideSpool!!.hasFilament)
    }

    @Test
    fun `an update without AMS data keeps it`() =
        assertEquals(parse(full).copy(bedTemp = 91.0), afterUpdate("""{"print":{"bed_temper":91.0}}"""))

    @Test
    fun `an update changes only what it mentions`() {
        val status = afterUpdate("""{"print":{"ams":{"ams":[{"id":"0","humidity":"4","tray":[{"id":"2","tray_color":"00FF00FF"}]}]}}}""")
        assertEquals(4, status.unit.humidity)
        assertEquals(45.8, status.unit.temperature!!, 0.0)
        assertEquals(AmsSlot(2, "PLA", "00FF00FF"), status.unit.slots!![2])
        assertEquals(parse(full).unit.slots!! - status.unit.slots!!.toSet(), listOf(AmsSlot(2, "PLA", "6F5034FF")))
        assertEquals(1, status.ams!!.trayNow)
    }

    @Test
    fun `a slot with only its number is now empty`() {
        val status = afterUpdate("""{"print":{"ams":{"ams":[{"id":"0","tray":[{"id":"3"}]}]}}}""")
        assertEquals(listOf(true, true, true, false), status.unit.slots!!.map { it.hasFilament })
    }

    @Test
    fun `a slot update about something else doesn't empty it`() {
        val status = afterUpdate("""{"print":{"ams":{"ams":[{"id":"0","tray":[{"id":"3","remain":50}]}]}}}""")
        assertEquals(parse(full), status)
    }

    @Test
    fun `an empty list means there is no AMS`() =
        assertEquals(emptyList<AmsUnit>(), afterUpdate("""{"print":{"ams":{"ams":[]}}}""").ams!!.units)

    @Test
    fun `the active spool is found across several units`() {
        fun unit(id: Int, slots: Int) = AmsUnit(id, slots = List(slots) { AmsSlot(it, "PLA") })
        val ams = AmsStatus(listOf(unit(0, 4), unit(1, 4), unit(128, 1)))

        assertEquals(listOf(0 to 0), activeSlots(ams.copy(trayNow = 0)))
        assertEquals(listOf(1 to 2), activeSlots(ams.copy(trayNow = 6)))
        assertEquals(listOf(128 to 0), activeSlots(ams.copy(trayNow = 128)))
        assertEquals(emptyList<Any>(), activeSlots(ams.copy(trayNow = 254)))
        assertEquals(emptyList<Any>(), activeSlots(ams.copy(trayNow = 255)))
        assertEquals(emptyList<Any>(), activeSlots(ams))
        assertTrue(ams.copy(trayNow = 254).isOutsideSpoolActive)
    }

    @Test
    fun `unreadable AMS data doesn't hide the temperatures`() {
        for (ams in listOf("5", "\"x\"", "[]", """{"ams":"x"}""", """{"ams":[{"id":"x"}]}""", """{"ams":[{"id":"0","temp":""}]}""", "null")) {
            val status = parse("""{"print":{"bed_temper":90.0,"ams":$ams}}""")
            assertEquals(ams, 90.0, status.bedTemp!!, 0.0)
            assertNull(ams, status.ams)
        }
    }
}
