package pl.busowi.core.data

import java.time.LocalDate

data class Stop(
    val id: Int,
    val name: String,
    val code: String,
    val lat: Double,
    val lon: Double,
)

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

data class Route(val id: Int, val style: RouteStyle, val longName: String)

data class RouteVariant(
    val pattern: Int,
    val direction: Int,
    val headsign: String,
    val tripCount: Int,
    val stops: List<Stop>,
)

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
    val serviceDate: LocalDate,
    val route: RouteStyle,
    val routeId: Int,
    val headsign: String,
    val realtimeTripId: String?,
    val stops: List<TripStop>,
)
