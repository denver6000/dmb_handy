package com.dmballesteros.dmbhandy.ui.workshop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dmballesteros.dmbhandy.R
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.profile.ProfileField
import com.dmballesteros.dmbhandy.ui.edit.ADD_STEPS
import com.dmballesteros.dmbhandy.ui.edit.EditPrinterUiState
import com.dmballesteros.dmbhandy.ui.edit.modelNote
import kotlin.math.sin

/** Stands for the printer that is being added. Saved printers count from 1. */
internal const val NEW_PRINTER = 0L

class AddActions(
    val reset: () -> Unit = {},
    val change: (ProfileField, String) -> Unit = { _, _ -> },
    val next: () -> Unit = {},
    /** False when there's no earlier question. */
    val back: () -> Boolean = { false },
)

private val ERROR_INK = Color(0xFFFFB3A3)

/** The panel below the new printer, with one question at a time. [onTop] tells where its upper edge is, in pixels. */
@Composable
internal fun BoxScope.AddPanel(form: EditPrinterUiState, actions: AddActions, time: () -> Float, alpha: () -> Float, onTop: (Float) -> Unit) {
    val field = form.step
    val model = PrinterModel.fromSerial(form.serial)
    // Before there's a serial we can't know the printer, so the user picks which picture to see.
    var picked by rememberSaveable { mutableStateOf(PrinterScreen.Keys) }
    val screen = PrinterScreen.of(model) ?: picked
    val number = ADD_STEPS.indexOf(field) + 1
    val error = when {
        field in form.invalidFields -> when (field) {
            ProfileField.Name -> "Enter a name"
            ProfileField.Host -> "Enter an address such as 192.168.1.50"
            ProfileField.Serial -> "The serial number has 15 letters or digits"
            ProfileField.AccessCode -> "The access code has 8 characters"
        }
        form.serialAlreadySaved && field == ProfileField.Serial -> "This printer is already in your Workshop"
        form.encryptionFailed -> "Couldn’t store the access code securely. Try again."
        else -> null
    }

    Column(
        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 12.dp).fillMaxWidth()
            .onGloballyPositioned { onTop(it.boundsInParent().top) }
            .graphicsLayer { this.alpha = alpha() }
            .clip(RoundedCornerShape(24.dp)).background(Color(0xF2171B1F)).border(1.5.dp, Color(0x61C8DAE6), RoundedCornerShape(24.dp))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.semantics { contentDescription = "Question $number of ${ADD_STEPS.size}" }, Arrangement.spacedBy(6.dp)) {
            for (i in ADD_STEPS.indices) Box(
                Modifier.weight(1f).height(4.dp).background(if (i < number) AMBER_INK else Color(0xFF3A434A), RoundedCornerShape(50)),
            )
        }
        Text(
            when (field) {
                ProfileField.Serial -> "What’s the serial number?"
                ProfileField.Host -> "What’s the IP address?"
                ProfileField.AccessCode -> "What’s the access code?"
                ProfileField.Name -> "What will you call it?"
            },
            color = INK, style = textStyle(20, 26, 600),
        )
        if (field == ProfileField.Serial && PrinterScreen.of(model) == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in PrinterScreen.entries) Text(
                kind.label,
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (kind == screen) Color(0xFF46515A) else Color(0xFF20252A))
                    .clickable(role = Role.RadioButton) { picked = kind }.padding(vertical = 12.dp),
                color = if (kind == screen) INK else SOFT_INK, style = textStyle(14, 20, 600), textAlign = TextAlign.Center, maxLines = 1,
            )
        }
        findIt(field, screen)?.let { help ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                ScreenPicture(screen, field, help.line, time)
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(help.steps, color = INK, style = textStyle(15, 20))
                    help.note?.let { Text(it, color = Color(0xFFFFC567), style = textStyle(14, 18)) }
                }
            }
        }
        AnswerField(form.value(field), field, error != null, onChange = { actions.change(field, it) }, onNext = actions.next)
        val hint = if (field == ProfileField.Serial) modelNote(form.serial) else null
        (error ?: hint)?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (error != null) ERROR_INK else Color(0xFFFFC567), style = textStyle(15, 20))
        }
        Text(
            if (field == ADD_STEPS.last()) "Add printer" else "Next",
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AMBER_INK)
                .clickable(enabled = !form.isSaving, role = Role.Button, onClick = actions.next).padding(vertical = 14.dp),
            color = Color(0xFF1E1400), style = textStyle(16, 20, 600), textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AnswerField(value: String, field: ProfileField, isWrong: Boolean, onChange: (String) -> Unit, onNext: () -> Unit) {
    var isVisible by remember(field) { mutableStateOf(false) }
    val isSecret = field == ProfileField.AccessCode
    val style = textStyle(18, 24, 500)
    BasicTextField(
        value, onChange,
        Modifier.fillMaxWidth().semantics {
            contentDescription = when (field) {
                ProfileField.Serial -> "Serial number"
                ProfileField.Host -> "IP address"
                ProfileField.AccessCode -> "Access code"
                ProfileField.Name -> "Name"
            }
        },
        textStyle = style.copy(color = INK),
        singleLine = true,
        cursorBrush = SolidColor(AMBER_INK),
        visualTransformation = if (isSecret && !isVisible) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = when (field) {
            ProfileField.Serial -> KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, KeyboardType.Ascii, ImeAction.Next)
            ProfileField.Host -> KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
            ProfileField.AccessCode -> KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next)
            ProfileField.Name -> KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done)
        },
        keyboardActions = KeyboardActions { onNext() },
        decorationBox = { input ->
            Row(
                Modifier.height(52.dp).background(Color(0xFF0B0E10), RoundedCornerShape(12.dp))
                    .border(1.5.dp, if (isWrong) ERROR_INK else Color(0xFF7C8790), RoundedCornerShape(12.dp)).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { input() }
                if (isSecret) Box(
                    Modifier.size(52.dp).clickable(role = Role.Button) { isVisible = !isVisible }, Alignment.Center,
                ) {
                    Icon(
                        painterResource(if (isVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        contentDescription = if (isVisible) "Hide access code" else "Show access code", tint = SOFT_INK,
                    )
                }
            }
        },
    )
}

/** The printer's own screen, with the line to look for lighting up. */
@Composable
private fun ScreenPicture(screen: PrinterScreen, field: ProfileField, line: String, time: () -> Float) = Row(
    Modifier.width(158.dp).height(96.dp).background(Color(0xFF2B3238), RoundedCornerShape(12.dp)).border(1.dp, Color(0xFF5A666F), RoundedCornerShape(12.dp))
        .padding(8.dp).clearAndSetSemantics {},
    Arrangement.spacedBy(6.dp),
) {
    // On the small screen the serial number is the last line.
    val marked = if (field == ProfileField.AccessCode || field == ProfileField.Serial && screen == PrinterScreen.Keys) 2 else 1
    Column(
        Modifier.weight(1f).fillMaxHeight().background(Color(0xFF0B0E10), RoundedCornerShape(6.dp)).padding(5.dp), Arrangement.SpaceEvenly,
    ) {
        for (row in 0..2) if (row == marked) Text(
            line,
            Modifier.fillMaxWidth().drawBehind {
                val glow = 0.55f + 0.45f * sin(time() * 3)
                drawRoundRect(AMBER_INK.copy(alpha = 0.16f * glow), cornerRadius = CornerRadius(4.dp.toPx()))
                drawRoundRect(AMBER_INK.copy(alpha = 0.4f + 0.6f * glow), cornerRadius = CornerRadius(4.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            }.padding(horizontal = 5.dp, vertical = 4.dp),
            color = Color(0xFFFFC567), style = textStyle(11, 14, 600), maxLines = 1, softWrap = false,
        ) else Box(Modifier.padding(start = 5.dp).fillMaxWidth(if (row == 0) 0.7f else 0.5f).heightIn(6.dp).background(Color(0xFF46515A), RoundedCornerShape(3.dp)))
    }
    if (screen == PrinterScreen.Keys) Canvas(Modifier.width(40.dp).fillMaxHeight()) {
        // Four arrow keys. For the serial number it's the lower one that you need.
        val key = 13.dp.toPx()
        for (i in 0..3) rotate(i * 90f) {
            val isNeeded = i == 2 && field == ProfileField.Serial
            val color = if (isNeeded) AMBER_INK else Color(0xFF7C8790)
            val pressed = if (isNeeded) (1.5f + 1.5f * sin(time() * 5)) * density else 0f
            val top = center.y - key * 1.45f - pressed
            drawPath(
                Path().apply {
                    moveTo(center.x, top)
                    lineTo(center.x + key * 0.45f, top + key * 0.6f)
                    lineTo(center.x - key * 0.45f, top + key * 0.6f)
                    close()
                },
                color,
            )
        }
        val isOk = field == ProfileField.Host
        drawRoundRect(
            if (isOk) AMBER_INK else Color(0xFF5A666F), center - Offset(key * 0.4f, key * 0.4f), Size(key * 0.8f, key * 0.8f), CornerRadius(key * 0.25f),
        )
    }
}

/** The line from the printer down to the panel. */
@Composable
internal fun AddLink(camera: () -> RoomCamera, spot: () -> Point3, panelTop: () -> Float, alpha: () -> Float) = Canvas(Modifier.fillMaxSize()) {
    val view = camera()
    val (x, y) = view.project(spot() + Point3(0f, 19.5f, 3f)) ?: return@Canvas
    if (panelTop() <= y) return@Canvas
    drawLine(AMBER_INK.copy(alpha = 0.8f * alpha()), Offset(x, y), Offset(x, panelTop()), 1.6f * view.scale)
    drawCircle(AMBER_INK.copy(alpha = alpha()), 3.2f * view.scale, Offset(x, y))
}
