package com.dmballesteros.dmbhandy.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmballesteros.dmbhandy.R
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.printer.Support
import com.dmballesteros.dmbhandy.data.profile.ProfileField
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme

@Composable
fun EditPrinterScreen(
    onDone: () -> Unit,
    viewModel: EditPrinterViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.isDone) {
        if (state.isDone) onDone()
    }

    EditPrinterContent(
        state = state,
        isEditing = viewModel.isEditing,
        onFieldChange = viewModel::onFieldChange,
        onSave = viewModel::save,
        onBack = onDone,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPrinterContent(
    state: EditPrinterUiState,
    isEditing: Boolean,
    onFieldChange: (ProfileField, String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    fun errorFor(field: ProfileField, message: String) = message.takeIf { field in state.invalidFields }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isEditing) "Edit printer" else "Add printer") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FormField(
                label = "Name",
                value = state.name,
                onValueChange = { onFieldChange(ProfileField.Name, it) },
                error = errorFor(ProfileField.Name, "Enter a name"),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
            FormField(
                label = "IP address",
                value = state.host,
                onValueChange = { onFieldChange(ProfileField.Host, it) },
                error = errorFor(ProfileField.Host, "Enter an address such as 192.168.1.50"),
                hint = "On the printer: Settings > WLAN",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            FormField(
                label = "Serial number",
                value = state.serial,
                onValueChange = { onFieldChange(ProfileField.Serial, it) },
                error = errorFor(ProfileField.Serial, "The serial has 15 letters or digits")
                    ?: "This printer is already saved".takeIf { state.serialAlreadySaved },
                hint = modelNote(state.serial) ?: "On the printer: bottom of Settings",
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                ),
            )
            AccessCodeField(
                value = state.accessCode,
                onValueChange = { onFieldChange(ProfileField.AccessCode, it) },
                error = errorFor(ProfileField.AccessCode, "The access code has 8 characters"),
                hint = if (isEditing) "Leave blank to keep the current code" else "On the printer: Settings > WLAN",
            )
            if (state.encryptionFailed) {
                Text(
                    "Couldn't store the access code securely. Try again.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(onClick = onSave, enabled = !state.isSaving, modifier = Modifier.fillMaxWidth()) {
                Text("Save")
            }
        }
    }
}

@Composable
private fun AccessCodeField(value: String, onValueChange: (String) -> Unit, error: String?, hint: String) {
    var isVisible by remember { mutableStateOf(false) }

    FormField(
        label = "Access code",
        value = value,
        onValueChange = onValueChange,
        error = error,
        hint = hint,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { isVisible = !isVisible }) {
                Icon(
                    painterResource(if (isVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                    contentDescription = if (isVisible) "Hide access code" else "Show access code",
                )
            }
        },
    )
}

/** Says which model a serial belongs to, and what won't work with it. Null while we can't tell. */
internal fun modelNote(serial: String): String? {
    val model = PrinterModel.fromSerial(serial) ?: return null
    return when (model.support) {
        Support.Full -> "Model: ${model.label}"
        Support.NoCamera -> "Model: ${model.label}. Its camera isn't supported yet."
        Support.NotYet -> "Model: ${model.label}. It isn't supported yet, so it won't connect."
    }
}

/** A text field that shows its error in place of its hint. */
@Composable
private fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    hint: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val supportingText = error ?: hint
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = supportingText?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        trailingIcon = trailingIcon,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Preview
@Composable
private fun EditPrinterPreview() {
    DMBHandyTheme {
        EditPrinterContent(
            state = EditPrinterUiState(
                name = "Garage P1S",
                host = "10.66.0.999",
                invalidFields = setOf(ProfileField.Host),
            ),
            isEditing = false,
            onFieldChange = { _, _ -> },
            onSave = {},
            onBack = {},
        )
    }
}
