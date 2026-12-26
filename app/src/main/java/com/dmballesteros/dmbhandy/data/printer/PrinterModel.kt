package com.dmballesteros.dmbhandy.data.printer

enum class Support {
    /** Status and camera. Only the P1S has been tried on a real printer. */
    Full,

    /** Status should work, but the camera sends video, which the app can't show yet. */
    NoCamera,

    /** Uses newer certificates that the app doesn't trust yet, so it can't connect. */
    NotYet,
}

/** The Bambu models we can tell apart. The prefixes come from community lists; only 01P has been checked. */
enum class PrinterModel(val label: String, val serialPrefix: String, val support: Support) {
    P1P("P1P", "01S", Support.Full),
    P1S("P1S", "01P", Support.Full),
    A1("A1", "039", Support.Full),
    A1Mini("A1 mini", "030", Support.Full),
    X1C("X1C", "00M", Support.NoCamera),
    X1E("X1E", "03W", Support.NoCamera),
    P2S("P2S", "22E", Support.NotYet),
    H2D("H2D", "094", Support.NotYet),
    H2DPro("H2D Pro", "239", Support.NotYet);

    companion object {
        /** Null for a model we don't know. Works on a serial that is only partly typed. */
        fun fromSerial(serial: String): PrinterModel? =
            entries.find { serial.trim().startsWith(it.serialPrefix, ignoreCase = true) }
    }
}
