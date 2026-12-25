package com.dmballesteros.dmbhandy.ui.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.data.profile.ProfileField
import com.dmballesteros.dmbhandy.data.profile.SaveResult
import com.dmballesteros.dmbhandy.data.profile.findInvalidFields
import com.dmballesteros.dmbhandy.navigation.EditPrinterRoute
import com.dmballesteros.dmbhandy.navigation.NEW_PROFILE
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.inject.Inject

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
) {
    /** Leaves out the values, so the access code can't end up in a log. */
    override fun toString() = "EditPrinterUiState(invalidFields=$invalidFields, isDone=$isDone)"
}

@HiltViewModel
class EditPrinterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PrinterProfileRepository,
) : ViewModel() {
    // Navigation stores each route argument under its property name.
    private val profileId: Long = savedStateHandle[EditPrinterRoute::profileId.name] ?: NEW_PROFILE
    val isEditing = profileId != NEW_PROFILE

    private val _state = MutableStateFlow(EditPrinterUiState())
    val state = _state.asStateFlow()

    init {
        if (isEditing) viewModelScope.launch { loadProfile() }
    }

    private suspend fun loadProfile() {
        val profile = repository.get(profileId)
        _state.update {
            if (profile == null) it.copy(isDone = true)
            else it.copy(name = profile.name, host = profile.host, serial = profile.serial)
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

    fun save() {
        val form = _state.value
        if (form.isSaving || form.isDone) return

        val name = form.name.trim()
        val host = form.host.trim()
        val serial = form.serial.trim()
        val accessCode = form.accessCode.trim()

        val invalidFields = findInvalidFields(name, host, serial, accessCode, isEditing)
        _state.update {
            it.copy(invalidFields = invalidFields, encryptionFailed = false, isSaving = invalidFields.isEmpty())
        }
        if (invalidFields.isNotEmpty()) return

        viewModelScope.launch {
            try {
                val result = if (isEditing) {
                    // A blank box means "keep the saved code", which the repository expects as null.
                    val newCode = accessCode.ifEmpty { null }
                    repository.update(PrinterProfile(profileId, name, host, serial), newCode)
                } else {
                    repository.add(name, host, serial, accessCode)
                }
                _state.update {
                    it.copy(
                        isSaving = false,
                        isDone = result == SaveResult.Saved,
                        serialAlreadySaved = result == SaveResult.SerialAlreadySaved,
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
