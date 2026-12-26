package com.dmballesteros.dmbhandy.ui.printer

import com.dmballesteros.dmbhandy.data.printer.AmsUnit

/** Bambu's own apps show these levels as letters, from A for the driest. Null when the AMS doesn't measure it. */
internal fun humidityText(level: Int?): String? = when (level) {
    5 -> "Very dry (A)"
    4 -> "Dry (B)"
    3 -> "Humid (C), check the desiccant"
    2 -> "Very humid (D), check the desiccant"
    1 -> "Wet (E), check the desiccant"
    else -> null
}

/** "AMS" when there is only one, otherwise "AMS 1", "AMS 2" and so on. */
internal fun unitName(unit: AmsUnit, all: List<AmsUnit>) = if (all.size == 1) "AMS" else "AMS ${all.indexOf(unit) + 1}"

/** Turns the printer's RRGGBBAA into the AARRGGBB that Android uses. Null if it isn't a colour. */
internal fun argbOf(rrggbbaa: String?): Int? {
    if (rrggbbaa?.length != 8 || rrggbbaa.startsWith('-')) return null
    val rgba = rrggbbaa.toLongOrNull(16) ?: return null
    val alpha = rgba and 0xFF
    return ((alpha shl 24) or (rgba shr 8)).toInt()
}

/** A rough name, so a spool can be told apart without seeing its colour. */
internal fun colorName(argb: Int): String {
    if (argb ushr 24 == 0) return "Clear"
    val red = (argb shr 16 and 0xFF) / 255f
    val green = (argb shr 8 and 0xFF) / 255f
    val blue = (argb and 0xFF) / 255f
    val brightest = maxOf(red, green, blue)
    val range = brightest - minOf(red, green, blue)

    if (brightest < 0.15f) return "Black"
    val strength = range / brightest // 0 is grey, 1 is a pure colour
    if (strength < 0.12f) return if (brightest > 0.9f) "White" else "Grey"

    // Where the colour sits on a colour wheel: 0 is red, 120 green, 240 blue.
    val angle = when (brightest) {
        red -> ((green - blue) / range * 60 + 360) % 360
        green -> (blue - red) / range * 60 + 120
        else -> (red - green) / range * 60 + 240
    }
    return when {
        angle < 15 || angle >= 345 -> if (strength < 0.7f && brightest > 0.8f) "Pink" else "Red"
        angle < 45 -> if (brightest < 0.65f) "Brown" else "Orange"
        angle < 70 -> "Yellow"
        angle < 165 -> "Green"
        angle < 195 -> "Cyan"
        angle < 250 -> "Blue"
        angle < 300 -> "Purple"
        else -> "Pink"
    }
}
