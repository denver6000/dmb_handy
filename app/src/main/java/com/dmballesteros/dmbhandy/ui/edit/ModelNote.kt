package com.dmballesteros.dmbhandy.ui.edit

import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.printer.Support

/** Says which model a serial belongs to, and what won't work with it. Null while we can't tell. */
internal fun modelNote(serial: String): String? {
    val model = PrinterModel.fromSerial(serial) ?: return null
    return when (model.support) {
        Support.Full -> "Model: ${model.label}"
        Support.NoCamera -> "Model: ${model.label}. Its camera isn't supported yet."
        Support.NotYet -> "Model: ${model.label}. It isn't supported yet, so it won't connect."
    }
}
