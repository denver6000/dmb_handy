package com.dmballesteros.dmbhandy.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.data.profile.ProfileField
import com.dmballesteros.dmbhandy.data.profile.SaveResult
import com.dmballesteros.dmbhandy.data.profile.findInvalidFields
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.inject.Inject

/** The questions when adding a printer, in order. The serial comes first, as it tells us which printer to draw. */
internal val ADD_STEPS = listOf(ProfileField.Serial, ProfileField.Host, ProfileField.AccessCode, ProfileField.Name)

data class EditPrinterUiState(
    val name: String = "",
    val host: String = "",
    val serial: String = "",
    val accessCode: String = "",
    val invalidFields: Set<ProfileField> = emptySet(),
    val serialAlreadySaved: Boolean = false,
    val encryptionFailed: Boolean = false,
    val isSaving: Boolean = false,
    val isDone: Boolean = false,
    /** The question that is showing, when they are asked one at a time. */
    val step: ProfileField = ADD_STEPS.first(),
    /** The saved printer that is being changed, or null when adding one. Only [step] can be changed then. */
    val editingId: Long? = null,
    /** After saving: the connection still uses the old address or code. */
    val needsReconnect: Boolean = false,
) {
    fun value(field: ProfileField) = when (field) {
        ProfileField.Name -> name
        ProfileField.Host -> host
        ProfileField.Serial -> serial
        ProfileField.AccessCode -> accessCode
    }

    /** Leaves out the values, so the access code can't end up in a log. */
    override fun toString() = "EditPrinterUiState(invalidFields=$invalidFields, isDone=$isDone)"
}

@HiltViewModel
class EditPrinterViewModel @Inject constructor(
    private val repository: PrinterProfileRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(EditPrinterUiState())
    val state = _state.asStateFlow()

    /** Starts changing one [field] of a saved printer. The access code isn't loaded, so its box starts empty. */
    fun edit(id: Long, field: ProfileField) {
        viewModelScope.launch {
            val profile = repository.get(id) ?: return@launch
            _state.value = EditPrinterUiState(profile.name, profile.host, profile.serial, step = field, editingId = id)
        }
    }

    fun onFieldChange(field: ProfileField, value: String) = _state.update {
        val changed = when (field) {
            ProfileField.Name -> it.copy(name = value)
            ProfileField.Host -> it.copy(host = value)
            ProfileField.Serial -> it.copy(serial = value, serialAlreadySaved = false)
            ProfileField.AccessCode -> it.copy(accessCode = value)
        }
        changed.copy(invalidFields = it.invalidFields - field)
    }

    /** Starts again with an empty form, which also forgets the access code. */
    fun reset() {
        _state.value = EditPrinterUiState()
    }

    /** Goes to the next question if the answer to this one is right. After the last one it saves the printer. */
    fun next() {
        val form = _state.value
        val step = form.step
        val invalid = findInvalidFields(form.name.trim(), form.host.trim(), form.serial.trim(), form.accessCode.trim(), isEditing = false)
        if (step in invalid) {
            _state.update { it.copy(invalidFields = setOf(step)) }
            return
        }
        if (step == ADD_STEPS.last()) return save()
        viewModelScope.launch {
            // Say this now, and not after three more questions.
            val isSaved = step == ProfileField.Serial && repository.profiles.first().any { it.serial.equals(form.serial.trim(), ignoreCase = true) }
            _state.update {
                when {
                    it.step != step -> it // tapped twice
                    isSaved -> it.copy(serialAlreadySaved = true)
                    else -> it.copy(step = ADD_STEPS[ADD_STEPS.indexOf(step) + 1]).withSuggestedName()
                }
            }
        }
    }

    /** Goes back one question. False when this is already the first. */
    fun back(): Boolean {
        val index = ADD_STEPS.indexOf(_state.value.step)
        if (index > 0) _state.update { it.copy(step = ADD_STEPS[index - 1]) }
        return index > 0
    }

    private fun EditPrinterUiState.withSuggestedName(): EditPrinterUiState {
        val model = PrinterModel.fromSerial(serial)
        return if (step == ProfileField.Name && name.isBlank() && model != null) copy(name = "My ${model.label}") else this
    }

    fun save() {
        val form = _state.value
        if (form.isSaving || form.isDone) return

        val name = form.name.trim()
        val host = form.host.trim()
        val serial = form.serial.trim().uppercase() // as it is in the printer's certificate
        val accessCode = form.accessCode.trim()

        val id = form.editingId
        // An empty code means "keep the saved one", but not when the code is what is being changed.
        val invalidFields = findInvalidFields(name, host, serial, accessCode, isEditing = id != null && form.step != ProfileField.AccessCode)
        _state.update {
            it.copy(invalidFields = invalidFields, encryptionFailed = false, isSaving = invalidFields.isEmpty())
        }
        if (invalidFields.isNotEmpty()) return

        viewModelScope.launch {
            try {
                val newCode = accessCode.ifEmpty { null }
                val needsReconnect = id != null && (newCode != null || host != repository.get(id)?.host)
                val result = if (id != null) {
                    repository.update(PrinterProfile(id, name, host, serial), newCode)
                } else {
                    repository.add(name, host, serial, accessCode)
                }
                _state.update {
                    it.copy(
                        isSaving = false,
                        isDone = result == SaveResult.Saved,
                        needsReconnect = needsReconnect,
                        accessCode = if (result == SaveResult.Saved) "" else it.accessCode,
                        serialAlreadySaved = result == SaveResult.SerialAlreadySaved,
                        step = if (result == SaveResult.SerialAlreadySaved) ProfileField.Serial else it.step,
                    )
                }
            } catch (_: GeneralSecurityException) {
                showEncryptionFailed()
            } catch (_: ProviderException) { // Keystore's own failures
                showEncryptionFailed()
            }
        }
    }

    private fun showEncryptionFailed() =
        _state.update { it.copy(isSaving = false, encryptionFailed = true) }
}
