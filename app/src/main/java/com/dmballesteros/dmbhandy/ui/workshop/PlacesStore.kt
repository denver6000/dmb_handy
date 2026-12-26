package com.dmballesteros.dmbhandy.ui.workshop

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Remembers which spot in the Workshop each printer stands on. */
@Singleton
class PlacesStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = context.getSharedPreferences("workshop_places", Context.MODE_PRIVATE)
    private val _places = MutableStateFlow(
        file.all.mapNotNull { (id, spot) -> id.toLongOrNull()?.let { key -> (spot as? Int)?.let { key to it } } }.toMap(),
    )
    val places: StateFlow<Map<Long, Int>> = _places.asStateFlow()

    fun save(places: Map<Long, Int>) {
        _places.value = places
        file.edit {
            clear()
            for ((id, spot) in places) putInt(id.toString(), spot)
        }
    }
}
