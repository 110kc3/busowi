package pl.busowi.core.search

import pl.busowi.core.data.Route

private val DIGITS = Regex("\\d+")

class RouteCatalog(routes: List<Route>) {

    val all: List<Route> = routes.sortedWith(compareBy<Route>({ it.style.type != 0 }, { naturalKey(it.style.shortName) }, { it.style.shortName }))

    private val byId = all.associateBy { it.id }

    fun route(id: Int): Route? = byId[id]

    fun search(query: String, limit: Int = 40): List<Route> {
        val normalized = normalizeForSearch(query).replace(" ", "")
        if (normalized.isEmpty()) return emptyList()
        return all
            .filter { normalizeForSearch(it.style.shortName).replace(" ", "").startsWith(normalized) }
            .sortedBy { it.style.shortName.length }
            .take(limit)
    }

    private fun naturalKey(name: String): String {
        val number = DIGITS.find(name)?.value?.padStart(6, '0') ?: "999999"
        val letters = name.filter { !it.isDigit() }
        return "$letters|$number"
    }
}
