package pl.busowi.core.routing

import pl.busowi.core.data.RouteStyle
import pl.busowi.core.data.Stop
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.time.instantOf
import pl.busowi.core.time.secondsSinceServiceDayStart
import pl.busowi.core.time.serviceDateAt
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

sealed interface JourneyLeg {
    val from: Stop
    val to: Stop
    val departure: Instant
    val arrival: Instant
}

data class RideLeg(
    val tripId: Int,
    val route: RouteStyle,
    val headsign: String,
    override val from: Stop,
    override val to: Stop,
    override val departure: Instant,
    override val arrival: Instant,
    val boardingSequence: Int,
    val serviceDate: LocalDate,
    val realtimeTripId: String?,
) : JourneyLeg

data class WalkLeg(
    override val from: Stop,
    override val to: Stop,
    override val departure: Instant,
    override val arrival: Instant,
) : JourneyLeg

data class Journey(val legs: List<JourneyLeg>) {
    val departure: Instant get() = legs.first().departure
    val arrival: Instant get() = legs.last().arrival
    val rides: List<RideLeg> get() = legs.filterIsInstance<RideLeg>()
}

class JourneyPlanner(private val repository: TimetableRepository, stops: List<Stop>) {
    private val stopById = stops.associateBy { it.id }
    private val stopCount = (stops.maxOfOrNull { it.id } ?: -1) + 1
    private val footpaths = Footpaths.build(stops)
    private var cachedTable: ConnectionTable? = null

    @Synchronized
    fun connectionsFor(date: LocalDate): ConnectionTable =
        cachedTable?.takeIf { it.serviceDate == date }
            ?: ConnectionTable.load(repository, date).also { cachedTable = it }

    fun plan(origins: Set<Int>, targets: Set<Int>, departure: Instant, alternatives: Int = 3): List<Journey> {
        val date = serviceDateAt(departure)
        val table = connectionsFor(date)
        val router = ConnectionScanRouter(table, footpaths, stopCount)
        val journeys = ArrayList<Journey>()
        var searchFrom = secondsSinceServiceDayStart(date, departure)
        repeat(alternatives) {
            val raw = router.earliestArrival(origins, targets, searchFrom) ?: return journeys
            val journey = toJourney(raw, table, searchFrom)
            if (journeys.lastOrNull()?.arrival == journey.arrival) journeys.removeAt(journeys.lastIndex)
            if (journeys.none { it.legs == journey.legs }) journeys.add(journey)
            val firstRide = raw.legs.firstOrNull { it is RawLeg.Ride } as RawLeg.Ride? ?: return journeys
            searchFrom = table.departureTime[firstRide.enterConnection] + 1
        }
        return journeys
    }

    private fun toJourney(raw: RawJourney, table: ConnectionTable, requestedSeconds: Int): Journey {
        val rides = raw.legs.filterIsInstance<RawLeg.Ride>()
        val summaries = repository.tripSummaries(rides.map { table.tripIds[table.trip[it.enterConnection]] })
        val legs = ArrayList<JourneyLeg>()
        var clock = firstDepartureSeconds(raw, table, requestedSeconds)
        raw.legs.forEach { leg ->
            when (leg) {
                is RawLeg.Walk -> {
                    legs.add(WalkLeg(stop(leg.fromStop), stop(leg.toStop), at(table, clock), at(table, clock + leg.seconds)))
                    clock += leg.seconds
                }
                is RawLeg.Ride -> {
                    val denseTrip = table.trip[leg.enterConnection]
                    val tripId = table.tripIds[denseTrip]
                    val serviceDate = table.tripServiceDates[denseTrip]
                    val summary = summaries.getValue(tripId)
                    legs.add(RideLeg(
                        tripId = tripId,
                        route = summary.route,
                        headsign = summary.headsign,
                        from = stop(table.departureStop[leg.enterConnection]),
                        to = stop(table.arrivalStop[leg.exitConnection]),
                        departure = at(table, table.departureTime[leg.enterConnection]),
                        arrival = at(table, table.arrivalTime[leg.exitConnection]),
                        boardingSequence = table.departureSequence[leg.enterConnection],
                        serviceDate = serviceDate,
                        realtimeTripId = repository.realtimeTripId(tripId, serviceDate),
                    ))
                    clock = table.arrivalTime[leg.exitConnection] + TRANSFER_SLACK_SECONDS
                }
            }
        }
        return Journey(legs)
    }

    private fun firstDepartureSeconds(raw: RawJourney, table: ConnectionTable, requestedSeconds: Int): Int {
        val walksBeforeFirstRide = raw.legs.takeWhile { it is RawLeg.Walk }.sumOf { (it as RawLeg.Walk).seconds }
        val firstRide = raw.legs.firstOrNull { it is RawLeg.Ride } as RawLeg.Ride? ?: return requestedSeconds
        return table.departureTime[firstRide.enterConnection] - walksBeforeFirstRide
    }

    private fun stop(id: Int): Stop = stopById.getValue(id)

    private fun at(table: ConnectionTable, seconds: Int): Instant = instantOf(table.serviceDate, seconds)
}

fun Journey.duration(): Duration = Duration.between(departure, arrival)
