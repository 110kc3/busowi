package pl.busowi.core.data

import pl.busowi.core.search.naturalRouteOrder

class StopLines(private val repository: TimetableRepository) {
    private val patternRoutes: Map<Int, Set<Int>> by lazy { repository.patternRoutes() }
    private val routeStyles: Map<Int, RouteStyle> by lazy { repository.routes().associate { it.id to it.style } }

    fun linesAt(stopIds: Collection<Int>): List<RouteStyle> =
        repository.patternsAt(stopIds)
            .flatMap { patternRoutes[it].orEmpty() }
            .distinct()
            .mapNotNull(routeStyles::get)
            .distinctBy { it.shortName }
            .sortedWith(naturalRouteOrder)
}
