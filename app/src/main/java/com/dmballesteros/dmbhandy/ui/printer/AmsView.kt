package com.dmballesteros.dmbhandy.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dmballesteros.dmbhandy.data.printer.AmsSlot
import com.dmballesteros.dmbhandy.data.printer.AmsStatus
import com.dmballesteros.dmbhandy.data.printer.AmsUnit
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme
import kotlin.math.roundToInt

/** Every AMS the printer reports. Without one, the outside spool. Nothing until the printer has told us. */
@Composable
internal fun FilamentView(ams: AmsStatus?, outsideSpool: AmsSlot?, modifier: Modifier = Modifier) {
    val units = ams?.units ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (unit in units) AmsUnitView(unitName(unit, units), unit, isActive = { ams.isActive(unit, it) })
        if (outsideSpool != null && (units.isEmpty() || ams.isOutsideSpoolActive)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Outside spool", style = MaterialTheme.typography.titleMedium)
                Spool(outsideSpool, ams.isOutsideSpoolActive)
            }
        }
    }
}

@Composable
private fun AmsUnitView(name: String, unit: AmsUnit, isActive: (AmsSlot) -> Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (slot in unit.slots.orEmpty()) Spool(slot, isActive(slot), Modifier.weight(1f))
        }
        humidityText(unit.humidity)?.let { StatusRow("Humidity", it) }
        // An AMS without a sensor may send 0.
        unit.temperature?.takeIf { it > 0 }?.let { StatusRow("Temperature", "${it.roundToInt()} °C") }
    }
}

@Composable
private fun Spool(slot: AmsSlot, isActive: Boolean, modifier: Modifier = Modifier) {
    val argb = argbOf(slot.color).takeIf { slot.hasFilament }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .border(2.dp, if (isActive) colors.primary else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(8.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The outline keeps a black spool visible on a dark page, and a white one on a light page.
        Box(Modifier.size(40.dp).background(argb?.let(::Color) ?: Color.Transparent, CircleShape).border(1.dp, colors.outline, CircleShape))
        Text(if (slot.hasFilament) slot.type.orEmpty() else "Empty", style = MaterialTheme.typography.titleSmall, maxLines = 1)
        if (argb != null) Text(colorName(argb), style = MaterialTheme.typography.bodySmall)
        if (isActive) Text("In use", style = MaterialTheme.typography.labelMedium, color = colors.primary)
    }
}

@Preview(showBackground = true)
@Composable
private fun FilamentPreview() {
    val slots = listOf(
        AmsSlot(0, "ABS-S", "FFFFFFFF"),
        AmsSlot(1, "ABS", "000000FF"),
        AmsSlot(2, "PLA", "6F5034FF"),
        AmsSlot(3),
    )
    DMBHandyTheme {
        FilamentView(AmsStatus(listOf(AmsUnit(0, humidity = 5, temperature = 45.8, slots)), trayNow = 1), null, Modifier.padding(16.dp))
    }
}
