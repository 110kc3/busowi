package pl.busowi.core.search

import pl.busowi.core.data.Route
import pl.busowi.core.data.RouteStyle

private val DIGITS = Regex("\\d+")

val naturalRouteOrder: Comparator<RouteStyle> =
    compareBy<RouteStyle>({ it.type != 0 }, { naturalKey(it.shortName) }, { it.shortName })

private fun naturalKey(name: String): String {
    val number = DIGITS.find(name)?.value?.padStart(6, '0') ?: "999999"
    val letters = name.filter { !it.isDigit() }
    return "$letters|$number"
}

class RouteCatalog(routes: List<Route>) {

    val all: List<Route> = routes.sortedWith(compareBy(naturalRouteOrder) { it.style })

    private val byKey = all.associateBy { it.key }

    fun route(key: String): Route? = byKey[key]

    fun search(query: String, limit: Int = 40): List<Route> {
        val normalized = normalizeForSearch(query).replace(" ", "")
        if (normalized.isEmpty()) return emptyList()
        return all
            .filter { normalizeForSearch(it.style.shortName).replace(" ", "").startsWith(normalized) }
            .sortedBy { it.style.shortName.length }
            .take(limit)
    }
}
