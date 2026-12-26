package com.dmballesteros.dmbhandy.data.printer

/** The print that is on the printer now, as it names it. */
data class PrintJob(val gcodeFile: String, val name: String) {
    /** The name to show, without endings such as ".gcode.3mf". */
    val title: String get() = name.ifBlank { gcodeFile.substringAfterLast('/') }.withoutEnding()

    /** Which plate is printing, if the name says so. */
    val plate: Int? get() = PLATE.find(gcodeFile)?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Where the file could be, best guess first. On ours it was in the main folder, under exactly the name in
     * gcode_file. That name can also point into the printer's own memory, so the print's name is tried as well.
     */
    fun possiblePaths(): List<String> {
        val fileName = gcodeFile.substringAfterLast('/').takeIf { it.endsWith(".3mf", ignoreCase = true) }
        val fromName = name.substringAfterLast('/').withoutEnding().takeIf { it.isNotBlank() }
        val names = listOfNotNull(fileName, fromName?.let { "$it.gcode.3mf" }, fromName?.let { "$it.3mf" }).distinct()
        val folders = names.flatMap { listOf("/$it", "/cache/$it") }
        return (listOfNotNull(gcodeFile.takeIf { fileName != null && it.startsWith("/") }) + folders).distinct()
    }
}

private val PLATE = Regex("""plate_(\d+)\.gcode""")

private fun String.withoutEnding() = removeSuffix(".3mf").removeSuffix(".gcode")
