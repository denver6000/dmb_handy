package com.dmballesteros.dmbhandy.ui.workshop

import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmballesteros.dmbhandy.ui.printer.PrintViewState
import kotlin.math.roundToInt

internal val INK = Color(0xFFF1F3F4)
internal val SOFT_INK = Color(0xFFC9D0D5)
internal val AMBER_INK = Color(0xFFFFB23E)

// The design uses Barlow and Barlow Semi Condensed. Until those are in the app, these look closest.
internal val TEXT_FONT: FontFamily = FontFamily.SansSerif
internal val NUMBER_FONT = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.SemiBold))

/** Text of the design: its size and the height of its line, in design pixels. */
internal fun textStyle(size: Int, line: Int, weight: Int = 400, font: FontFamily = TEXT_FONT) = TextStyle(
    fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), fontFamily = font,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

internal fun numbers(size: Int, line: Int) = textStyle(size, line, 600, NUMBER_FONT)

/**
 * Draws [content] as a sheet that floats in the room. It's laid out flat, 350 wide, and [matrix] then turns every
 * pixel to where it belongs. Touches don't go through that matrix, so buttons only work when it [isStill]: straight
 * ahead at its real size, where it can be laid out in its place instead.
 */
@Composable
internal fun FloatingSheet(
    height: Float, scale: Float, matrix: () -> FloatArray?, alpha: () -> Float, modifier: Modifier = Modifier, isStill: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val turned = Matrix()
    val outline = remember { android.graphics.Path() }
    val shadow = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    // One dp is one pixel of the design here, whatever the phone's own settings are.
    CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) {
        Box(
            modifier
                .offset { if (isStill) matrix()?.let { IntOffset(it[2].roundToInt(), it[5].roundToInt()) } ?: IntOffset.Zero else IntOffset.Zero }
                .drawWithContent {
                    val values = if (isStill) FLAT else matrix() ?: return@drawWithContent
                    val seen = alpha()
                    if (seen <= 0.01f) return@drawWithContent
                    turned.setValues(values)
                    drawIntoCanvas {
                        val canvas = it.nativeCanvas
                        canvas.save()
                        canvas.concat(turned)
                        if (seen < 1f) canvas.saveLayerAlpha(-60 * scale, -40 * scale, size.width + 60 * scale, size.height + 80 * scale, (seen * 255).toInt())
                        // A soft shadow, only around the sheet as that is see-through. Older phones can't blur it.
                        if (Build.VERSION.SDK_INT >= 28) {
                            val round = 24 * scale
                            outline.rewind()
                            outline.addRoundRect(0f, 0f, size.width, size.height, round, round, android.graphics.Path.Direction.CW)
                            canvas.save()
                            canvas.clipOutPath(outline)
                            shadow.setShadowLayer(25 * scale, 0f, 18 * scale, 0x73000000)
                            canvas.drawPath(outline, shadow)
                            canvas.restore()
                        }
                        drawContent()
                        if (seen < 1f) canvas.restore()
                        canvas.restore()
                    }
                }
                .requiredSize(PANEL_WIDTH.dp, height.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        0f to Color(0xED2B3339), 0.45f to Color(0xF2111417), 1f to Color(0xF2111417),
                        start = Offset.Zero, end = Offset(PANEL_WIDTH * scale * 0.55f, height * scale * 1.2f),
                    ),
                )
                .border(1.5.dp, Color(0x61C8DAE6), RoundedCornerShape(24.dp)),
            content = content,
        )
    }
}

private val FLAT = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

/** Two arrows pointing outwards: tap to zoom in. */
@Composable
private fun ZoomIcon() = Canvas(Modifier.size(44.dp)) {
    scale(size.width / 24, Offset.Zero) {
        val path = Path().apply {
            moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f)
            moveTo(20f, 4f); lineTo(13f, 11f)
            moveTo(10f, 20f); lineTo(4f, 20f); lineTo(4f, 14f)
            moveTo(4f, 20f); lineTo(11f, 13f)
        }
        drawPath(path, AMBER_INK, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun percentText(percent: Int?, signSize: Int): AnnotatedString = buildAnnotatedString {
    append(percent?.toString() ?: "–")
    withStyle(SpanStyle(fontSize = signSize.sp)) { append("%") }
}

@Composable
private fun ProgressBar(percent: Int?, color: Int, height: Int) {
    // Black filament would disappear on the dark panel
    val outline = if (Color(color).luminance() < 0.05f) Modifier.border(1.5.dp, Color(0x8CC8DAE6), RoundedCornerShape(50)) else Modifier
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)).background(Color(0xFF3A434A))) {
        Box(Modifier.fillMaxWidth((percent ?: 0) / 100f).height(height.dp).clip(RoundedCornerShape(50)).background(Color(color)).then(outline))
    }
}

/**
 * The progress bar, which is also a slider for the layers. It shows the printer's percentage, until you pick a layer to
 * look at. Then it follows that layer, and a paler part shows how far the print really is.
 */
@Composable
private fun LayerBar(page: PrinterPage, shownLayer: Int?) = Canvas(Modifier.fillMaxWidth().height(44.dp)) {
    val percent = (page.percent ?: 0) / 100f
    val part = if (shownLayer == null) percent else ((shownLayer - 1) / (page.layers - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val color = Color(page.color)
    val high = 20.dp.toPx()
    val top = (size.height - high) / 2
    val round = CornerRadius(high / 2)
    fun bar(part: Float, color: Color, style: DrawStyle = Fill) =
        drawRoundRect(color, Offset(0f, top), Size((size.width * part).coerceAtLeast(high), high), round, style)
    bar(1f, Color(0xFF3A434A))
    if (shownLayer != null && percent > 0) bar(percent, color.copy(alpha = 0.35f))
    if (part > 0) {
        bar(part, color)
        // Black filament would disappear on the dark panel
        if (color.luminance() < 0.05f) bar(part, Color(0x8CC8DAE6), Stroke(1.5.dp.toPx()))
    }
    if (page.hasShape) {
        val knob = Offset(size.width * part, size.height / 2)
        drawCircle(Color(0x66000000), 20.dp.toPx(), knob + Offset(0f, 2.dp.toPx()))
        drawCircle(INK, 17.dp.toPx(), knob)
        drawCircle(color, 8.dp.toPx(), knob)
    }
}

internal const val STOP_QUESTION = "Stop this print?"
internal const val STOP_WARNING = "You can’t continue it later."

internal fun smallButton(page: PrinterPage, shownLayer: Int?): String? = when {
    page.print is PrintViewState.Failed -> "Try again"
    shownLayer != null -> "Live"
    else -> null
}

/** The print panel as seen from the printer, with few and large words. [BAR_MIDDLE] and others say what you can touch. */
@Composable
internal fun PrintPanelFar(page: PrinterPage, shownLayer: Int?, notice: String?, asksStop: Boolean) = Box(Modifier.fillMaxSize().padding(horizontal = BAR_LEFT.dp)) {
    if (!page.isOnline) {
        Column(Modifier.fillMaxSize().padding(top = 18.dp, bottom = 22.dp), Arrangement.SpaceBetween) {
            Box(Modifier.align(Alignment.End)) { ZoomIcon() }
            Text("Can’t reach this printer", color = INK, style = numbers(54, 60))
            Text("Tap for help", color = SOFT_INK, style = textStyle(30, 38))
        }
        return@Box
    }
    val word = page.headline
    if (word == null) Text(percentText(page.percent, 62), Modifier.offset(y = 8.dp), color = INK, style = numbers(124, 112))
    else Text(word, Modifier.offset(y = 18.dp), color = INK, style = numbers(64, 112), maxLines = 1)
    Column(Modifier.align(Alignment.TopEnd).offset(y = 18.dp), Arrangement.spacedBy(12.dp)) {
        ZoomIcon()
        TurnIcon()
    }
    if (page.isPrinting) {
        Text(if (page.isPaused) "Paused" else page.timeLeft ?: "–", Modifier.offset(y = 131.dp), color = INK, style = numbers(44, 48), maxLines = 1)
        Box(Modifier.offset(y = (BAR_MIDDLE - 22).dp)) { LayerBar(page, shownLayer) }
    }
    if (asksStop) {
        Column(Modifier.offset(y = 222.dp).fillMaxWidth()) {
            Text(STOP_QUESTION, color = INK, style = numbers(42, 46), maxLines = 1)
            Text(STOP_WARNING, color = SOFT_INK, style = textStyle(25, 34, 500), maxLines = 1)
        }
        return@Box
    }
    val button = smallButton(page, shownLayer).takeIf { notice == null }
    val message = notice ?: page.layerMessage(shownLayer).takeIf { page.isPrinting }
    if (message != null) Box(Modifier.offset(y = SMALL_BUTTON.top.dp).width((if (button == null) 302 else 194).dp).height(38.dp), Alignment.CenterStart) {
        val isLong = message.length > if (button == null) 26 else 17
        Text(message, color = INK, style = if (isLong) textStyle(18, 19, 500) else textStyle(24, 30, 500), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (button != null) Box(
        Modifier.offset((SMALL_BUTTON.left - BAR_LEFT).dp, SMALL_BUTTON.top.dp).size((SMALL_BUTTON.right - SMALL_BUTTON.left).dp, 38.dp)
            .background(AMBER_INK, RoundedCornerShape(12.dp)),
        Alignment.Center,
    ) { Text(button, color = Color(0xFF1E1400), style = textStyle(if (button.length > 5) 20 else 24, 30, 600), maxLines = 1) }
    Row(Modifier.offset(y = 262.dp).fillMaxWidth(), Arrangement.SpaceBetween) {
        for ((label, heat) in listOf("Nozzle " to page.nozzle, "Bed " to page.bed)) {
            val text = buildAnnotatedString {
                withStyle(SpanStyle(SOFT_INK, 28.sp, FontWeight.Medium, fontFamily = TEXT_FONT)) { append(label) }
                append(heat.degrees?.let { "$it°" } ?: "–")
            }
            Text(text, color = INK, style = numbers(44, 48), maxLines = 1)
        }
    }
}

/** The print panel straight ahead, with everything we know. */
@Composable
internal fun PrintPanelOpen(page: PrinterPage, notice: String?, time: () -> Float) = Column(
    // The keys are below it.
    Modifier.fillMaxWidth().height((if (page.isOnline) 330f else PRINT_PANEL_HEIGHT).dp).padding(16.dp), Arrangement.SpaceBetween,
) {
    if (!page.isOnline) {
        Text("Can’t reach this printer", Modifier.padding(top = 8.dp), color = INK, style = textStyle(24, 30, 600))
        Text(
            (page.state.problem ?: "Check that it’s switched on and on the same Wi-Fi as your phone.") + " The app keeps trying by itself.",
            color = SOFT_INK, style = textStyle(17, 26),
        )
        Spacer(Modifier.height(52.dp))
        return@Column
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val word = page.headline
        if (word == null) Text(percentText(page.percent, 38), color = INK, style = numbers(76, 66))
        else Text(word, color = INK, style = numbers(48, 66), maxLines = 1)
        if (page.isPrinting) Column(horizontalAlignment = Alignment.End) {
            Text(if (page.isPaused) "Paused, time left" else "Time left", color = SOFT_INK, style = textStyle(15, 20))
            Text(page.timeLeft ?: "–", color = INK, style = numbers(28, 32), maxLines = 1)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(notice ?: if (page.isPrinting) "Layer ${page.layer} of ${page.layers}" else "Nothing is printing", color = INK, style = textStyle(15, 20, 500))
            if (notice == null) Text(page.filament, color = SOFT_INK, style = textStyle(15, 20, 500), maxLines = 1)
        }
        ProgressBar(if (page.isPrinting) page.percent else 0, page.color, 14)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HeatTile("Nozzle", page.nozzle, isBed = false, time, Modifier.weight(1f))
        HeatTile("Bed", page.bed, isBed = true, time, Modifier.weight(1f))
    }
}

@Composable
private fun HeatTile(label: String, heat: Heat, isBed: Boolean, time: () -> Float, modifier: Modifier) = Box(modifier.height(112.dp)) {
    // The pictures are drawn in design pixels, so make those the right size first.
    Canvas(Modifier.fillMaxSize()) { inDesignPixels { drawHeat(heat.warmth, isBed, time()) } }
    Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 10.dp)) {
        Text(label, color = Color(0xFFF1E4DA), style = textStyle(15, 20))
        Text(heat.degrees?.let { "$it °C" } ?: "–", color = INK, style = numbers(32, 36), maxLines = 1)
        Text(heat.note, color = Color(0xFFF1E4DA), style = textStyle(14, 18), maxLines = 1)
    }
}

/** The AMS panel as seen from the printer. */
@Composable
internal fun AmsPanelFar(page: PrinterPage) = Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp), Arrangement.SpaceBetween) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(page.amsName, color = INK, style = numbers(40, 44))
        ZoomIcon()
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        for (spool in page.spools) {
            Box(Modifier.size(70.dp).border(4.dp, if (spool.isActive) AMBER_INK else Color.Transparent, CircleShape), Alignment.Center) {
                Box(
                    Modifier.size(52.dp).background(spool.color?.let(::Color) ?: Color.Transparent, CircleShape)
                        .border(1.5.dp, Color(0x8CC8DAE6), CircleShape),
                    Alignment.Center,
                ) {
                    if (spool.color != null) Box(Modifier.size(20.dp).background(Color(0xFF15181B), CircleShape).border(2.dp, Color(0xFF8E99A1), CircleShape))
                }
            }
        }
    }
    if (page.humidity != null || page.amsTemperature != null) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        val isDamp = (page.humidity ?: 5) <= 3
        Text(page.humidity?.let(::humidityWord).orEmpty(), color = if (isDamp) AMBER_INK else Color(0xFF8FD3F4), style = numbers(44, 48), maxLines = 1)
        Text(page.amsTemperature?.let { "${Math.round(it)}°" }.orEmpty(), color = INK, style = numbers(44, 48))
    }
}

/** The AMS panel straight ahead. */
@Composable
internal fun AmsPanelOpen(page: PrinterPage, time: () -> Float, turn: () -> Float) = Column(
    Modifier.fillMaxSize().padding(horizontal = 7.dp, vertical = 14.dp), Arrangement.SpaceBetween,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(page.amsName, color = INK, style = textStyle(18, 24, 600))
        Text(page.inUse.orEmpty(), color = Color(0xFFFFC567), style = textStyle(15, 20))
    }
    Box(Modifier.fillMaxWidth().height(110.dp)) {
        Canvas(Modifier.fillMaxSize()) { inDesignPixels { drawSpools(page.spools, turn()) } }
        Row(Modifier.fillMaxSize()) {
            for (spool in page.spools) Column(Modifier.weight(1f).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(spool.type ?: "Empty", color = INK, style = textStyle(15, 19, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(spool.name, color = SOFT_INK, style = textStyle(14, 17), maxLines = 1)
            }
        }
    }
    if (page.humidity == null && page.amsTemperature == null) {
        Text("Doesn’t measure humidity or temperature", Modifier.padding(horizontal = 9.dp), color = SOFT_INK, style = textStyle(14, 18))
        return@Column
    }
    Row(Modifier.padding(horizontal = 5.dp), Arrangement.spacedBy(8.dp)) {
        page.humidity?.let { level ->
            AirTile("Humidity", humidityWord(level), if (level <= 3) "Check desiccant" else "Level ${'F' - level}", Modifier.weight(1f)) {
                drawHumidity((5 - level) / 4f, time())
            }
        }
        page.amsTemperature?.let { degrees ->
            AirTile("Temperature", "${Math.round(degrees)} °C", "Inside", Modifier.weight(1f)) { drawAir(degrees.toFloat(), time()) }
        }
    }
}

@Composable
private fun AirTile(
    label: String, value: String, note: String, modifier: Modifier, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
) = Box(modifier.height(80.dp)) {
    Canvas(Modifier.fillMaxSize()) { inDesignPixels(draw) }
    Column(Modifier.align(Alignment.CenterStart).padding(start = 60.dp)) {
        Text(label, color = SOFT_INK, style = textStyle(14, 18), maxLines = 1)
        Text(value, color = INK, style = numbers(22, 26), maxLines = 1)
        Text(note, color = SOFT_INK, style = textStyle(14, 18), maxLines = 1)
    }
}

private fun humidityWord(level: Int) = listOf("Wet", "Very humid", "Humid", "Dry", "Very dry")[level - 1]

private fun androidx.compose.ui.graphics.drawscope.DrawScope.inDesignPixels(draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) =
    scale(density, Offset.Zero) {
        val whole = drawContext.size
        drawContext.size = whole / density
        draw()
        drawContext.size = whole
    }
