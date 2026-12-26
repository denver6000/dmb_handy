package com.dmballesteros.dmbhandy.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.ui.workshop.PrinterScene
import io.github.sceneview.SurfaceType

private const val NANOS_PER_ROUND = 6_000_000_000L
private val UNKNOWN_FILAMENT = Color(0xFFB8C4CC)

/** The printer in 3D, with the print as far as it is now. */
@Composable
internal fun PrintView(state: PrintViewState, printer: PrinterStatus, onRetry: () -> Unit) {
    if (state == PrintViewState.None) return
    Box(
        Modifier.fillMaxWidth().height(if (state is PrintViewState.Ready) 360.dp else 120.dp).background(Color(0xFF0B0D0F)),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            PrintViewState.None -> Unit
            is PrintViewState.Loading -> Text(state.message, color = Color.White)
            is PrintViewState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.reason, Modifier.padding(horizontal = 16.dp), color = Color.White, textAlign = TextAlign.Center)
                TextButton(onClick = onRetry) { Text("Try again", color = Color.White) }
            }
            is PrintViewState.Ready -> {
                // The printer doesn't tell us where the nozzle is, so it simply follows the outline.
                val nozzle = remember { mutableFloatStateOf(0f) }
                val isPrinting = printer.printState == "RUNNING"
                LaunchedEffect(isPrinting) {
                    while (isPrinting) withFrameNanos { nozzle.floatValue = it % NANOS_PER_ROUND / NANOS_PER_ROUND.toFloat() }
                }
                PrinterScene(
                    print = state.mesh,
                    layers = printer.layer ?: 0,
                    printColor = filamentColor(printer)?.let(::Color) ?: UNKNOWN_FILAMENT,
                    nozzlePart = { nozzle.floatValue },
                    modifier = Modifier.fillMaxSize(),
                    // This kind can be inside a page that scrolls.
                    surfaceType = SurfaceType.TextureSurface,
                )
            }
        }
    }
}

/** The colour of the spool in use, as AARRGGBB. Null when unknown or clear. */
internal fun filamentColor(printer: PrinterStatus): Int? {
    val ams = printer.ams ?: return null
    val spool = if (ams.isOutsideSpoolActive) {
        printer.outsideSpool
    } else {
        ams.units.orEmpty().firstNotNullOfOrNull { unit -> unit.slots.orEmpty().find { ams.isActive(unit, it) } }
    }
    val color = argbOf(spool?.color) ?: return null
    return if (color ushr 24 == 0) null else color or (0xFF shl 24)
}
