package pl.busowi.core.routing

import pl.busowi.core.data.RouteStyle
import pl.busowi.core.data.Stop
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.data.TripKey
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
    val tripKey: TripKey,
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
    fun connectionsFor(date: LocalDate, previousEveningSeconds: Int = 0, nextMorningSeconds: Int = 0): ConnectionTable =
        cachedTable?.takeIf {
            it.serviceDate == date && it.previousEveningSeconds >= previousEveningSeconds &&
                it.nextMorningSeconds >= nextMorningSeconds
        } ?: ConnectionTable.load(repository, date, previousEveningSeconds, nextMorningSeconds).also { cachedTable = it }

    fun plan(origins: Set<Int>, targets: Set<Int>, departure: Instant, alternatives: Int = 4): List<Journey> {
        val date = serviceDateAt(departure)
        val fromSeconds = secondsSinceServiceDayStart(date, departure)
        val table = connectionsFor(date, nextMorningSeconds = if (fromSeconds >= EVENING_START_SECONDS) NEXT_MORNING_SECONDS else 0)
        val router = ConnectionScanRouter(table, footpaths, stopCount)
        return collect(table, router, origins, targets, fromSeconds, alternatives)
    }

    fun planArrivingBy(origins: Set<Int>, targets: Set<Int>, arrival: Instant, alternatives: Int = 4): List<Journey> {
        if (origins.any { it in targets }) return emptyList()
        val date = serviceDateAt(arrival)
        val deadline = secondsSinceServiceDayStart(date, arrival)
        val table = connectionsFor(date, if (deadline < EARLY_DEADLINE_SECONDS) PREVIOUS_EVENING_SECONDS else 0)
        val router = ConnectionScanRouter(table, footpaths, stopCount)
        val latestDeparture = router.latestDeparture(origins, targets, deadline) ?: return emptyList()
        val walk = router.shortestWalk(origins, targets)?.let {
            TimedJourney(RawJourney(listOf(it), deadline), deadline - it.seconds)
        }
        var found = listOfNotNull(walk)
        var windowEnd = deadline
        for (lookback in ARRIVE_BY_LOOKBACK_STEPS_SECONDS) {
            val windowStart = latestDeparture - lookback
            val rides = rideJourneysDepartingBetween(table, router, origins, targets, windowStart..windowEnd, deadline)
                .filter { walk == null || it.duration < walk.duration }
            found = undominated(found + rides)
            if (found.size >= alternatives) break
            windowEnd = windowStart - 1
        }
        return found.takeLast(alternatives).map { toJourney(it.raw, table, it.departure) }
    }

    fun planEarlier(origins: Set<Int>, targets: Set<Int>, before: Instant, alternatives: Int = 3): List<Journey> {
        if (origins.any { it in targets }) return emptyList()
        val date = serviceDateAt(before)
        val beforeSeconds = secondsSinceServiceDayStart(date, before)
        val table = connectionsFor(
            date,
            previousEveningSeconds = if (beforeSeconds < EARLIER_LOOKBACK_STEPS_SECONDS.last()) PREVIOUS_EVENING_SECONDS else 0,
            nextMorningSeconds = if (beforeSeconds >= EVENING_START_SECONDS) NEXT_MORNING_SECONDS else 0,
        )
        val router = ConnectionScanRouter(table, footpaths, stopCount)
        val walkSeconds = router.shortestWalk(origins, targets)?.seconds ?: Int.MAX_VALUE
        var found = emptyList<TimedJourney>()
        var windowEnd = beforeSeconds - 1
        for (lookback in EARLIER_LOOKBACK_STEPS_SECONDS) {
            val windowStart = beforeSeconds - lookback
            val rides = rideJourneysDepartingBetween(table, router, origins, targets, windowStart..windowEnd, NO_DEADLINE)
                .filter { it.duration < walkSeconds }
            found = undominated(found + rides)
            if (found.count { it.departure < beforeSeconds } >= alternatives) break
            windowEnd = windowStart - 1
        }
        return found.filter { it.departure < beforeSeconds }.takeLast(alternatives).map { toJourney(it.raw, table, it.departure) }
    }

    private fun rideJourneysDepartingBetween(
        table: ConnectionTable,
        router: ConnectionScanRouter,
        origins: Set<Int>,
        targets: Set<Int>,
        window: IntRange,
        deadline: Int,
    ): List<TimedJourney> {
        val found = ArrayList<TimedJourney>()
        var searchFrom = window.first
        while (searchFrom <= window.last) {
            val reached = router.rideJourneys(origins, targets, searchFrom, deadline)
                .map { TimedJourney(it, firstDepartureSeconds(it, table, searchFrom)) }
            if (reached.isEmpty()) break
            found.addAll(reached)
            searchFrom = reached.minOf { it.departure } + 1
        }
        return found
    }

    private fun collect(
        table: ConnectionTable,
        router: ConnectionScanRouter,
        origins: Set<Int>,
        targets: Set<Int>,
        fromSeconds: Int,
        alternatives: Int,
    ): List<Journey> {
        val found = ArrayList<Journey>()
        var searchFrom = fromSeconds
        repeat(alternatives * 2) { round ->
            val raws = router.journeys(origins, targets, searchFrom).filter { round == 0 || it.rides > 0 }
            if (raws.isEmpty()) return@repeat
            raws.forEach { found.add(toJourney(it, table, searchFrom)) }
            val nextDeparture = raws.mapNotNull { raw -> raw.firstRide?.let { table.departureTime[it.enterConnection] } }.minOrNull()
                ?: return paretoFilter(found).take(alternatives)
            searchFrom = nextDeparture + 1
            if (paretoFilter(found).size >= alternatives) return paretoFilter(found).take(alternatives)
        }
        return paretoFilter(found).take(alternatives)
    }

    private fun toJourney(raw: RawJourney, table: ConnectionTable, requestedSeconds: Int): Journey {
        val rides = raw.legs.filterIsInstance<RawLeg.Ride>()
        val summaries = repository.tripSummaries(rides.map { table.tripIds[table.trip[it.enterConnection]] })
        val legs = ArrayList<JourneyLeg>()
        var clock = firstDepartureSeconds(raw, table, requestedSeconds)
        raw.legs.forEachIndexed { index, leg ->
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
                        tripKey = summary.key,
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
                    val changesToAnotherRide = raw.legs.drop(index + 1).any { it is RawLeg.Ride }
                    clock = table.arrivalTime[leg.exitConnection] + if (changesToAnotherRide) TRANSFER_SLACK_SECONDS else 0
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

private val ARRIVE_BY_LOOKBACK_STEPS_SECONDS = listOf(10 * 60, 20 * 60, 40 * 60, 60 * 60)
private val EARLIER_LOOKBACK_STEPS_SECONDS = listOf(30 * 60, 60 * 60, 90 * 60)
private const val NO_DEADLINE = Int.MAX_VALUE
private const val EARLY_DEADLINE_SECONDS = 8 * 3600
private const val PREVIOUS_EVENING_SECONDS = 6 * 3600
private const val EVENING_START_SECONDS = 18 * 3600
private const val NEXT_MORNING_SECONDS = 8 * 3600

private data class TimedJourney(val raw: RawJourney, val departure: Int) {
    val arrival: Int get() = raw.arrivalSeconds
    val duration: Int get() = arrival - departure

    fun dominates(other: TimedJourney): Boolean {
        val notWorse = departure >= other.departure && arrival <= other.arrival && raw.rides <= other.raw.rides
        val better = departure > other.departure || arrival < other.arrival || raw.rides < other.raw.rides
        return notWorse && better
    }
}

private fun undominated(journeys: List<TimedJourney>): List<TimedJourney> {
    val unique = journeys.distinctBy { Triple(it.departure, it.arrival, it.raw.rides) }
    return unique
        .filter { candidate -> unique.none { it.dominates(candidate) } }
        .sortedWith(compareBy({ it.departure }, { it.arrival }))
}

fun paretoFilter(journeys: List<Journey>): List<Journey> {
    val unique = journeys.distinctBy { it.legs }
    return unique
        .filter { candidate -> unique.none { other -> other !== candidate && dominates(other, candidate) } }
        .sortedWith(compareBy<Journey>({ it.departure }, { it.arrival }))
}

private fun dominates(a: Journey, b: Journey): Boolean {
    val notWorse = a.departure >= b.departure && a.arrival <= b.arrival && a.rides.size <= b.rides.size
    val better = a.departure > b.departure || a.arrival < b.arrival || a.rides.size < b.rides.size
    return notWorse && better
}
