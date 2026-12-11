package pl.busowi.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private const val RECENT_LIMIT = 8

class Favourites(context: Context) {
    private val preferences = context.getSharedPreferences("favourites", Context.MODE_PRIVATE)
    private val mutableNames = MutableStateFlow(load(KEY))
    private val mutableRecent = MutableStateFlow(load(RECENT_KEY))
    private val mutableWidgetStop = MutableStateFlow(preferences.getString(WIDGET_KEY, null))
    val names: StateFlow<List<String>> = mutableNames
    val recent: StateFlow<List<String>> = mutableRecent
    val widgetStop: StateFlow<String?> = mutableWidgetStop

    fun toggle(stopName: String) {
        val updated = if (stopName in mutableNames.value) mutableNames.value - stopName else mutableNames.value + stopName
        save(KEY, updated)
        mutableNames.value = updated
    }

    fun visited(stopName: String) {
        val updated = (listOf(stopName) + mutableRecent.value.filter { it != stopName }).take(RECENT_LIMIT)
        save(RECENT_KEY, updated)
        mutableRecent.value = updated
    }

    fun setWidgetStop(stopName: String) {
        preferences.edit().putString(WIDGET_KEY, stopName).apply()
        mutableWidgetStop.value = stopName
    }

    fun stopForWidget(): String? = mutableWidgetStop.value ?: mutableNames.value.firstOrNull()

    private fun save(key: String, values: List<String>) {
        preferences.edit().putString(key, values.joinToString(SEPARATOR)).apply()
    }

    private fun load(key: String): List<String> =
        preferences.getString(key, null)?.split(SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()

    private companion object {
        const val KEY = "stop_names"
        const val RECENT_KEY = "recent_stop_names"
        const val WIDGET_KEY = "widget_stop_name"
        const val SEPARATOR = "\n"
    }
}
