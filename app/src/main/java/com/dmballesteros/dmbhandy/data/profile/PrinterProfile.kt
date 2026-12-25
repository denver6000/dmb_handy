package com.dmballesteros.dmbhandy.data.profile

/** A saved printer as the UI sees it. The access code is left out on purpose. */
data class PrinterProfile(
    val id: Long,
    val name: String,
    val host: String,
    val serial: String,
)
