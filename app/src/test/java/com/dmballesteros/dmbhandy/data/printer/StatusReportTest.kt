package com.dmballesteros.dmbhandy.data.printer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusReportTest {
    private fun parse(json: String) = parseStatus(json.toByteArray())

    @Test
    fun `a full report is read and unknown fields are skipped`() = assertEquals(
        PrinterStatus(nozzleTemp = 210.5, bedTemp = 60.0, progress = 42, remainingMinutes = 95, ams = AmsStatus(units = emptyList())),
        parse(
            """{"print":{"nozzle_temper":210.5,"bed_temper":60,"mc_percent":42,"mc_remaining_time":95,
                "wifi_signal":"-45dBm","ams":{"ams":[]},"command":"push_status"}}""",
        ),
    )

    @Test
    fun `fields missing from a small update are null`() =
        assertEquals(PrinterStatus(bedTemp = 61.0), parse("""{"print":{"bed_temper":61.0}}"""))

    @Test
    fun `messages without a status give null`() {
        assertNull(parse("""{"info":{"command":"get_version"}}"""))
        assertNull(parse("""{"print":{"bed_temper":"""))
        assertNull(parse(""))
    }

    @Test
    fun `the light is read from its own lamp and kept until it changes`() {
        val on = parse("""{"print":{"lights_report":[{"node":"work_light","mode":"flashing"},{"node":"chamber_light","mode":"on"}]}}""")!!
        assertEquals(true, on.isLightOn)
        assertEquals(true, on.mergedWith(parse("""{"print":{"bed_temper":61.0}}""")!!).isLightOn)
        assertEquals(false, on.mergedWith(parse("""{"print":{"lights_report":[{"node":"chamber_light","mode":"off"}]}}""")!!).isLightOn)
    }

    @Test
    fun `an unusual light report does not hide the rest`() {
        assertEquals(PrinterStatus(bedTemp = 61.0), parse("""{"print":{"bed_temper":61.0,"lights_report":"on"}}"""))
        assertEquals(PrinterStatus(), parse("""{"print":{"lights_report":[{"node":"work_light","mode":"on"}]}}"""))
    }
}
