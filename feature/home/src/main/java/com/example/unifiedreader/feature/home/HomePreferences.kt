package com.example.unifiedreader.feature.home

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Home's layout and colour, kept in the app's preferences (the phone's own; the PC keeps its own). */
class HomePreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val layoutState = MutableStateFlow(read(KEY_LAYOUT, HomeLayout.Overview))
    private val colourState = MutableStateFlow(read(KEY_COLOUR, HomeColour.Lime))

    val layout: StateFlow<HomeLayout> = layoutState.asStateFlow()
    val colour: StateFlow<HomeColour> = colourState.asStateFlow()

    fun setLayout(layout: HomeLayout) {
        layoutState.value = layout
        prefs.edit { putString(KEY_LAYOUT, layout.name) }
    }

    fun setColour(colour: HomeColour) {
        colourState.value = colour
        prefs.edit { putString(KEY_COLOUR, colour.name) }
    }

    private inline fun <reified T : Enum<T>> read(key: String, fallback: T): T =
        prefs.getString(key, null)?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: fallback

    private companion object {
        const val PREFERENCES = "katana_home"
        const val KEY_LAYOUT = "layout"
        const val KEY_COLOUR = "colour"
    }
}
