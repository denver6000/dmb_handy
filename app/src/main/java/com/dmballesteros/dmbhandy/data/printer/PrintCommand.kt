package com.dmballesteros.dmbhandy.data.printer

/** What we can tell a printer to do with its print. [name] in small letters is also the word that the printer knows. */
enum class PrintCommand {
    Pause, Resume,

    /** Can't be undone. */
    Stop;

    /** Whether the printer's status shows that it was done. A state we don't know proves nothing. */
    fun isDone(status: PrinterStatus): Boolean = when (this) {
        Pause -> status.printState == "PAUSE"
        Resume -> status.printState == "RUNNING"
        Stop -> status.printState != null && !status.canStop
    }
}
