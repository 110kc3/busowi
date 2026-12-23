package pl.busowi.core.data

import java.time.LocalDate

data class Stop(
    val id: Int,
    val name: String,
    val code: String,
    val lat: Double,
    val lon: Double,
    val key: String,
)

data class TripKey(val routeKey: String, val shortName: String, val startSeconds: Int, val headsign: String)

data class StopGroup(val name: String, val stops: List<Stop>) {
    val stopIds: Set<Int> get() = stops.mapTo(HashSet()) { it.id }
}

data class RouteStyle(
    val shortName: String,
    val type: Int,
    val color: String,
    val textColor: String,
)

data class ScheduledDeparture(
    val tripId: Int,
    val tripKey: TripKey,
    val route: RouteStyle,
    val headsign: String,
    val stopId: Int,
    val sequence: Int,
    val serviceDate: LocalDate,
    val departureSeconds: Int,
    val realtimeTripId: String?,
) {
    val listKey: String get() = "$tripId-$serviceDate-$sequence"
}

data class TimetableHour(val serviceHour: Int, val departures: List<ScheduledDeparture>) {
    val isNextDay: Boolean get() = serviceHour >= 24
}

fun List<ScheduledDeparture>.byServiceHour(): List<TimetableHour> =
    groupBy { it.departureSeconds / 3600 }
        .map { (serviceHour, departures) -> TimetableHour(serviceHour, departures) }
        .sortedBy { it.serviceHour }

data class DepartureWindow(
    val departures: List<ScheduledDeparture>,
    val earlierOmitted: Boolean,
    val laterOmitted: Boolean,
)

data class PackageInfo(
    val schemaVersion: Int,
    val feedVersion: String,
    val source: String,
    val builtAt: String,
    val firstDate: LocalDate,
    val lastDate: LocalDate,
)

data class Route(val id: Int, val key: String, val style: RouteStyle, val longName: String)

data class RouteVariant(
    val pattern: Int,
    val direction: Int,
    val headsign: String,
    val tripCount: Int,
    val stops: List<Stop>,
) {
    val key: String get() = "$direction:" + stops.joinToString(",") { it.key }
}

fun List<RouteVariant>.indexToShow(chosenKey: String?, focusStopKey: String?): Int =
    indexOfFirst { it.key == chosenKey }.takeIf { it >= 0 }
        ?: indexOfFirst { variant -> variant.stops.any { it.key == focusStopKey } }.coerceAtLeast(0)

data class TripStop(
    val sequence: Int,
    val stop: Stop,
    val arrivalSeconds: Int,
    val departureSeconds: Int,
    val pickupType: Int,
    val dropOffType: Int,
)

data class TripDetails(
    val tripId: Int,
    val key: TripKey,
    val serviceDate: LocalDate,
    val route: RouteStyle,
    val headsign: String,
    val realtimeTripId: String?,
    val stops: List<TripStop>,
)
