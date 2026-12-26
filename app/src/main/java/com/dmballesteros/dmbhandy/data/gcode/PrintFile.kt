package com.dmballesteros.dmbhandy.data.gcode

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

private val plateName = Regex("""Metadata/plate_(\d+)\.gcode""")

/**
 * Reads a .gcode.3mf, which is a zip file with the G-code of one or more plates in it.
 *
 * Without a [plate], or if the file doesn't have that one, this takes the first. Null when there is no
 * G-code in it at all.
 *
 * @throws IOException if the file can't be read, for example because the download was cut off
 */
fun readPrintFile(file: File, plate: Int? = null): PrintShape? = ZipFile(file).use { zip ->
    val plates = zip.entries().asSequence()
        .mapNotNull { entry -> plateName.matchEntire(entry.name)?.let { it.groupValues[1].toInt() to entry } }
        .sortedBy { it.first }
        .toList()
    val chosen = plates.find { it.first == plate } ?: plates.firstOrNull() ?: return null
    zip.getInputStream(chosen.second).bufferedReader().use(::readPrintShape)
}
