package com.dmballesteros.dmbhandy.ui.workshop

import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.profile.ProfileField

/** The kinds of screens that printers have, each with its own menus. */
internal enum class PrinterScreen(val label: String, val exampleSerial: String) {
    /** A small screen with arrow keys beside it. */
    Keys("P1P, P1S", "01P00A…"),
    Touch("A1, A1 mini", "03900A…"),
    LargeTouch("X1C, X1E", "00M00A…");

    companion object {
        /** Null for a model whose menus we don't know. */
        fun of(model: PrinterModel?): PrinterScreen? = when (model) {
            PrinterModel.P1P, PrinterModel.P1S -> Keys
            PrinterModel.A1, PrinterModel.A1Mini -> Touch
            PrinterModel.X1C, PrinterModel.X1E -> LargeTouch
            else -> null
        }
    }
}

/** Where to find something on the printer: what to press, and the line to look for in the picture. */
internal data class FindIt(val steps: String, val line: String, val note: String? = null)

/**
 * From SimplyPrint's guide of June 2026, which is our only source for this. Not compared with real printers yet.
 * Null when there's nothing to look up.
 */
internal fun findIt(field: ProfileField, screen: PrinterScreen): FindIt? = when (field) {
    ProfileField.Serial -> FindIt(
        when (screen) {
            PrinterScreen.Keys -> "Open Settings and press down until you reach the bottom."
            PrinterScreen.Touch -> "Open Settings, go to page 2 and tap Device."
            PrinterScreen.LargeTouch -> "Open Settings. It’s on the General tab, next to Device Info."
        },
        "SN ${screen.exampleSerial}",
    )
    ProfileField.Host -> FindIt(network(screen), "IP 192.168.1.50")
    ProfileField.AccessCode -> FindIt(
        if (screen == PrinterScreen.LargeTouch) "It’s on the same page as the IP address." else "It’s on the same page, near the IP address.",
        "Access code 12ab…",
        "No code there? Turn on LAN Only Mode on that page first.".takeIf { screen == PrinterScreen.Touch },
    )
    ProfileField.Name -> null
}

private fun network(screen: PrinterScreen) = when (screen) {
    PrinterScreen.Keys -> "Open Settings, go to WLAN and press OK."
    PrinterScreen.Touch -> "Open Settings, go to page 3 and tap LAN Only Mode."
    PrinterScreen.LargeTouch -> "Tap the network icon on the home page."
}
