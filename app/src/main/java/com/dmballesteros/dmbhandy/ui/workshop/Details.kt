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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmballesteros.dmbhandy.data.profile.ProfileField
import com.dmballesteros.dmbhandy.ui.edit.EditPrinterUiState
import com.dmballesteros.dmbhandy.ui.printer.ProblemKind

// The back of the print card: the printer's saved details, to change them or to remove the printer.

class EditActions(
    val edit: (id: Long, field: ProfileField) -> Unit = { _, _ -> },
    val change: (ProfileField, String) -> Unit = { _, _ -> },
    val save: () -> Unit = {},
    val cancel: () -> Unit = {},
    val remove: (id: Long) -> Unit = {},
)

private val DANGER_INK = Color(0xFFFF9C8C)

/** What can be changed, in the order of the card. A different serial number would be a different printer. */
private val LINES = listOf(ProfileField.Name, ProfileField.Host, ProfileField.AccessCode)

/** The parts of the card that react to touch when seen from the printer: from which height to which. Null removes. */
internal val DETAIL_ZONES: List<Triple<ProfileField?, Float, Float>> =
    LINES.mapIndexed { i, field -> Triple(field, 74f + i * 96, 170f + i * 96) } + Triple(null, 362f, PRINT_PANEL_HEIGHT)

internal val ProfileField.label
    get() = when (this) {
        ProfileField.Name -> "Name"
        ProfileField.Host -> "IP address"
        ProfileField.AccessCode -> "Access code"
        ProfileField.Serial -> "Serial number"
    }

private fun PrinterPage.saved(field: ProfileField) = when (field) {
    ProfileField.Name -> name
    ProfileField.Host -> host
    ProfileField.AccessCode -> "Saved"
    ProfileField.Serial -> serial
}

/** A round arrow: turn the card around. */
@Composable
internal fun TurnIcon(size: Int = 44) = Canvas(Modifier.size(size.dp)) {
    scale(this.size.width / 24, Offset.Zero) {
        val path = Path().apply {
            moveTo(20f, 12f); cubicTo(20f, 16.4f, 16.4f, 20f, 12f, 20f); cubicTo(7.6f, 20f, 4f, 16.4f, 4f, 12f)
            cubicTo(4f, 7.6f, 7.6f, 4f, 12f, 4f); cubicTo(14.8f, 4f, 17.2f, 5.4f, 18.7f, 7.5f)
            moveTo(19.4f, 3f); lineTo(19.4f, 8f); lineTo(14.4f, 8f)
        }
        drawPath(path, AMBER_INK, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** How much of the card is used while typing. */
internal const val EDIT_HEIGHT = 350f

/** The details as seen from the printer. The heights match [DETAIL_ZONES]. */
@Composable
internal fun DetailsFar(page: PrinterPage) = Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 14.dp)) {
    Row(Modifier.fillMaxWidth().height(60.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("Details", color = INK, style = numbers(44, 48))
        TurnIcon()
    }
    for (field in LINES) Column(Modifier.height(96.dp)) {
        Text(field.label, color = SOFT_INK, style = textStyle(26, 32), maxLines = 1)
        Text(page.saved(field), color = INK, style = numbers(42, 46), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Box(Modifier.fillMaxWidth().height(1.5.dp).background(Color(0xFF46515A)))
    Box(Modifier.fillMaxWidth().height(76.dp), Alignment.CenterStart) { Text("Remove printer", color = DANGER_INK, style = numbers(40, 44)) }
}

/** The details straight ahead. They only react to touch while [isStill]. */
@Composable
internal fun DetailsOpen(page: PrinterPage, form: EditPrinterUiState, isStill: Boolean, actions: EditActions, time: () -> Float, onTurn: () -> Unit, onRemove: () -> Unit) {
    if (form.editingId == page.id) return ChangeOne(page, form, isStill, actions, time)
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp), Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Details", color = INK, style = textStyle(20, 26, 600))
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).semantics { contentDescription = "Turn the card around" }
                    .clickable(isStill, role = Role.Button, onClick = onTurn),
                Alignment.Center,
            ) { TurnIcon(26) }
        }
        for (field in LINES) Row(
            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp))
                .clickable(isStill, onClickLabel = "Change", role = Role.Button) { actions.edit(page.id, field) }.padding(horizontal = 12.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(field.label, color = SOFT_INK, style = textStyle(14, 18))
                Text(page.saved(field), color = INK, style = textStyle(17, 22, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (field == ProfileField.AccessCode) "Replace" else "Change", color = AMBER_INK, style = textStyle(15, 20, 600))
        }
        Column(Modifier.padding(horizontal = 12.dp)) {
            Text("Serial number, can’t be changed", color = SOFT_INK, style = textStyle(14, 18))
            Text(page.serial, color = SOFT_INK, style = textStyle(17, 22), maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(Color(0xFF46515A)))
        Box(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(isStill, role = Role.Button, onClick = onRemove).padding(horizontal = 12.dp),
            Alignment.CenterStart,
        ) { Text("Remove printer", color = DANGER_INK, style = textStyle(16, 22, 600)) }
    }
}

/** One detail with a box to type in, on the card itself. */
@Composable
private fun ChangeOne(page: PrinterPage, form: EditPrinterUiState, isStill: Boolean, actions: EditActions, time: () -> Float) {
    val field = form.step
    val screen = PrinterScreen.of(page.model) ?: PrinterScreen.Keys
    val error = form.errorFor(field)
    val focus = remember { FocusRequester() }
    LaunchedEffect(isStill, field) { if (isStill) focus.requestFocus() }
    // Only the upper part, as the keyboard may cover the rest
    Column(Modifier.fillMaxWidth().height(EDIT_HEIGHT.dp).padding(16.dp), Arrangement.SpaceBetween) {
        Text(
            when (field) {
                ProfileField.Name -> "Change the name"
                ProfileField.Host -> "Change the IP address"
                else -> "Replace the access code"
            },
            color = INK, style = textStyle(20, 26, 600),
        )
        findIt(field, screen)?.let { help ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ScreenPicture(screen, field, help.line, time)
                // The code is on the same page as the address, but here there was no earlier question that said which.
                val steps = if (field == ProfileField.AccessCode) findIt(ProfileField.Host, screen)?.steps else help.steps
                Text(steps.orEmpty(), Modifier.weight(1f), color = INK, style = textStyle(15, 20))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AnswerField(
                form.value(field), field, error != null, onChange = { actions.change(field, it) }, onNext = actions.save,
                Modifier.focusRequester(focus), isLast = true, isEnabled = isStill,
            )
            Text(
                error ?: if (field == ProfileField.Name) "" else "The app reconnects after saving.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (error != null) ERROR_INK else SOFT_INK, style = textStyle(14, 18),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Cancel", Modifier.weight(1f), isEnabled = isStill, onClick = actions.cancel)
            PanelButton("Save", Modifier.weight(1f), AMBER_INK, Color(0xFF1E1400), isStill && !form.isSaving, actions.save)
        }
    }
}

@Composable
internal fun PanelButton(
    text: String, modifier: Modifier = Modifier, background: Color = Color(0xFF333A41), ink: Color = INK, isEnabled: Boolean = true, onClick: () -> Unit,
) = Text(
    text,
    modifier.clip(RoundedCornerShape(14.dp)).background(background).clickable(isEnabled, role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
    color = ink, style = textStyle(16, 20, 600), textAlign = TextAlign.Center, maxLines = 1,
)

/** A panel at the bottom of the screen, below a printer that stands on its own. */
@Composable
internal fun BoxScope.BottomPanel(alpha: () -> Float, onTop: (Float) -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Column(
    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 12.dp).fillMaxWidth()
        .onGloballyPositioned { onTop(it.boundsInParent().top) }
        .graphicsLayer { this.alpha = alpha() }
        .clip(RoundedCornerShape(24.dp)).background(Color(0xF2171B1F)).border(1.5.dp, Color(0x61C8DAE6), RoundedCornerShape(24.dp))
        .then(modifier).padding(16.dp),
    Arrangement.spacedBy(12.dp),
) { content() }

/** For a printer that isn't connected: what may be wrong, and a way to fix that. */
@Composable
internal fun BoxScope.OfflinePanel(
    page: PrinterPage, alpha: () -> Float, onTop: (Float) -> Unit, onChange: (ProfileField) -> Unit, onDetails: () -> Unit, onRetry: () -> Unit,
) = BottomPanel(alpha, onTop) {
    val problem = page.state.problem
    val kind = page.state.problemKind
    Text(
        when {
            problem == null -> "Connecting…"
            kind == ProblemKind.WrongCode -> "Can’t log in"
            kind == ProblemKind.WrongPrinter -> "That’s another printer"
            else -> "Can’t reach the printer"
        },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = INK, style = textStyle(20, 26, 600),
    )
    Text(
        when {
            problem == null -> "Looking for it at ${page.host}."
            kind == ProblemKind.Unreachable -> "Is it on, and on the same Wi-Fi as your phone? Its IP address may also have changed. The app keeps trying by itself."
            else -> problem
        },
        color = SOFT_INK, style = textStyle(16, 22),
    )
    val fix = if (kind == ProblemKind.WrongCode) ProfileField.AccessCode else ProfileField.Host
    if (problem != null) PanelButton(
        if (fix == ProfileField.Host) "Change IP address" else "Replace access code", Modifier.fillMaxWidth(), AMBER_INK, Color(0xFF1E1400),
    ) { onChange(fix) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelButton("Details", Modifier.weight(1f), onClick = onDetails)
        if (problem != null) PanelButton("Try again", Modifier.weight(1f), onClick = onRetry)
    }
}

/** Asks before a printer is removed. */
@Composable
internal fun BoxScope.RemovePanel(page: PrinterPage, alpha: () -> Float, onTop: (Float) -> Unit, onKeep: () -> Unit, onRemove: () -> Unit) {
    var isPressed by rememberSaveable { mutableStateOf(false) }
    BottomPanel(alpha, onTop) {
        Text("Remove ${page.name}?", color = INK, style = textStyle(20, 26, 600))
        Text(
            "Its details are deleted from this phone, and you can’t undo that. The printer itself isn’t changed" + if (page.isPrinting) ", and its print continues." else ".",
            color = SOFT_INK, style = textStyle(16, 22),
        )
        PanelButton("Keep it", Modifier.fillMaxWidth(), onClick = onKeep)
        PanelButton("Remove", Modifier.fillMaxWidth().border(1.5.dp, DANGER_INK, RoundedCornerShape(14.dp)), Color(0xFF3A1D1B), Color(0xFFFFB4A8), !isPressed) {
            isPressed = true
            onRemove()
        }
    }
}
