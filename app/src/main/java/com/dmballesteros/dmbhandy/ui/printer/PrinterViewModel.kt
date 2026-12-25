package com.dmballesteros.dmbhandy.ui.printer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.navigation.toRoute
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.navigation.PrinterRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class PrinterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PrinterProfileRepository,
) : ViewModel() {
    val profileId = savedStateHandle.toRoute<PrinterRoute>().profileId

    // TODO: load the profile so the screen can show its name
    // Later: connect to the printer over MQTT
}
