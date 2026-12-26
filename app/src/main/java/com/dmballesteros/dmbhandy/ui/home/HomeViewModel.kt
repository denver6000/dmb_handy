package com.dmballesteros.dmbhandy.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.ui.workshop.PlacesStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    repository: PrinterProfileRepository,
    private val store: PlacesStore,
) : ViewModel() {
    /** Null until the database has answered, so "no printers" doesn't flash on screen first. */
    val printers: StateFlow<List<PrinterProfile>?> = repository.profiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialValue = null)

    /** Which spot of the Workshop each printer is on. */
    val places: StateFlow<Map<Long, Int>> = store.places

    fun savePlaces(places: Map<Long, Int>) = store.save(places)

    // TODO: delete a printer after the user confirms
}
