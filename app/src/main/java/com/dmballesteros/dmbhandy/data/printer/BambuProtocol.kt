package com.dmballesteros.dmbhandy.data.printer

/** What Bambu printers expect on top of standard MQTT. The camera port is for the P1 and A1 series. */
object BambuProtocol {
    const val MQTT_PORT = 8883
    const val CAMERA_PORT = 6000
    const val FILES_PORT = 990
    const val USERNAME = "bblp"

    /** Asks for every status field. After this the printer sends only what changes. */
    const val PUSH_ALL = """{"pushing":{"sequence_id":"1","command":"pushall"}}"""

    /**
     * Switches the light inside the printer. The times are only used for flashing, but community docs say that they must
     * always be there.
     */
    fun light(isOn: Boolean) =
        """{"system":{"sequence_id":"2","command":"ledctrl","led_node":"chamber_light","led_mode":"${if (isOn) "on" else "off"}",""" +
            """"led_on_time":500,"led_off_time":500,"loop_times":1,"interval_time":1000}}"""

    /** Community docs say that "param" is always empty. */
    fun print(command: PrintCommand) = """{"print":{"sequence_id":"3","command":"${command.name.lowercase()}","param":""}}"""

    /** Where the printer sends its status. */
    fun reportTopic(serial: String) = "device/$serial/report"

    /** Where the printer listens for commands. */
    fun requestTopic(serial: String) = "device/$serial/request"
}
