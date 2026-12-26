package com.dmballesteros.dmbhandy.data.printer

/** What the P1S expects on top of standard MQTT. */
object P1sProtocol {
    const val MQTT_PORT = 8883
    const val USERNAME = "bblp"

    /** Asks for every status field. After this the printer sends only what changes. */
    const val PUSH_ALL = """{"pushing":{"sequence_id":"1","command":"pushall"}}"""

    /** Where the printer sends its status. */
    fun reportTopic(serial: String) = "device/$serial/report"

    /** Where the printer listens for commands. */
    fun requestTopic(serial: String) = "device/$serial/request"
}
