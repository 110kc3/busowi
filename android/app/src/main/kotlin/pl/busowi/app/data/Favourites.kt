package pl.busowi.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class Favourites(context: Context) {
    private val preferences = context.getSharedPreferences("favourites", Context.MODE_PRIVATE)
    private val mutableNames = MutableStateFlow(load())
    val names: StateFlow<List<String>> = mutableNames

    fun toggle(stopName: String) {
        val updated = if (stopName in mutableNames.value) mutableNames.value - stopName else mutableNames.value + stopName
        preferences.edit().putString(KEY, updated.joinToString(SEPARATOR)).apply()
        mutableNames.value = updated
    }

    private fun load(): List<String> =
        preferences.getString(KEY, null)?.split(SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()

    private companion object {
        const val KEY = "stop_names"
        const val SEPARATOR = "\n"
    }
}
