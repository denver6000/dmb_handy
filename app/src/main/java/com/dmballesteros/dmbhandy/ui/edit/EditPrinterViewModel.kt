package com.dmballesteros.dmbhandy.ui.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.navigation.toRoute
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.navigation.EditPrinterRoute
import com.dmballesteros.dmbhandy.navigation.NEW_PROFILE
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class EditPrinterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PrinterProfileRepository,
) : ViewModel() {
    private val profileId = savedStateHandle.toRoute<EditPrinterRoute>().profileId
    val isEditing = profileId != NEW_PROFILE

    // TODO: hold the form fields and their errors, and load the saved profile when editing
    // TODO: validate, then add or update
}
