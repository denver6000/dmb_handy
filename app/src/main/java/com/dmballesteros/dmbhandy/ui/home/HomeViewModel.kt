package com.dmballesteros.dmbhandy.ui.home

import androidx.lifecycle.ViewModel
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: PrinterProfileRepository,
) : ViewModel() {
    // TODO: expose repository.profiles as a StateFlow for the screen
    // TODO: delete a printer after the user confirms
}
