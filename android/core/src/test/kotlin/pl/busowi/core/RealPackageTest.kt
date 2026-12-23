package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import pl.busowi.core.data.DepartureWindow
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.data.instant
import pl.busowi.core.realtime.LiveBoard
import pl.busowi.core.realtime.TripUpdatesParser
import pl.busowi.core.routing.ConnectionScanRouter
import pl.busowi.core.routing.ConnectionTable
import pl.busowi.core.routing.Footpaths
import pl.busowi.core.routing.Journey
import pl.busowi.core.routing.JourneyPlanner
import pl.busowi.core.routing.RawLeg
import pl.busowi.core.search.StopSearch
import pl.busowi.core.time.instantOf
import pl.busowi.core.time.secondsSinceServiceDayStart
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import kotlin.system.measureTimeMillis

class RealPackageTest {
    private val packagePath = System.getProperty("busowi.package").orEmpty()

    @Test
    fun exercisesTheRealPackage() {
        assumeTrue(packagePath.isNotEmpty())
        JdbcSqlDatabase.open(packagePath).use { database ->
            val repository = TimetableRepository(database)
            val info = repository.packageInfo()
            val stops = repository.stops()
            val search = StopSearch(stops)
            val now = instantOf(info.firstDate, 17 * 3600)
            val rynek = search.search("katowice rynek").first()
            val departures = repository.departures(rynek.stopIds, now)
            println("Departures at ${rynek.name}: ${departures.size}, first ${departures.take(3).map { it.route.shortName + " " + it.headsign }}")
            val realtimeFile = System.getenv("BUSOWI_REALTIME")
            if (!realtimeFile.isNullOrEmpty()) {
                val snapshot = TripUpdatesParser.parse(File(realtimeFile).readBytes())
                val liveNow = java.time.Instant.now()
                val board = LiveBoard.build(repository.departures(rynek.stopIds, liveNow), snapshot, liveNow)
                board.take(5).forEach { println("  ${it.departure.route.shortName} ${it.departure.headsign} scheduled ${it.scheduled} status ${it.status}") }
                println("Realtime trips ${snapshot.trips.size}, live departures on board ${board.count { it.status !is pl.busowi.core.realtime.LiveStatus.Scheduled }}")
            }
            val lines = pl.busowi.core.search.RouteCatalog(repository.routes())
            println("Lines ${lines.all.size}, first ${lines.all.take(8).map { it.style.shortName }}, search 8 -> ${lines.search("8").take(6).map { it.style.shortName }}")
            val line = lines.search("1").first()
            val variants = repository.routeVariants(line.id)
            println("Line ${line.style.shortName} variants ${variants.map { "${it.direction}:${it.headsign}:${it.tripCount}:${it.stops.size}" }}")
            val trip = repository.tripDetails(departures.first().tripId, departures.first().serviceDate)!!
            println("Trip ${trip.route.shortName} -> ${trip.headsign} stops ${trip.stops.size} first ${trip.stops.first().stop.name} last ${trip.stops.last().stop.name}")
            val timetable = repository.routeDeparturesOn(line.id, variants.first().stops.first().id, info.firstDate)
            println("Line ${line.style.shortName} timetable departures ${timetable.size}")
            println("Search 'plac' -> ${search.search("plac").size}, nearby Rynek ${search.nearby(50.2590, 19.0220, 3).map { it.group.name + " " + it.metres }}")
            val wide = repository.departureWindow(rynek.stopIds, now.minusSeconds(3600), now, now.plusSeconds(6 * 3600))
            println("Rynek wide window departures ${wide.departures.size}, omitted ${wide.earlierOmitted} ${wide.laterOmitted}")
            val vehiclesFile = System.getenv("BUSOWI_VEHICLES")
            if (!vehiclesFile.isNullOrEmpty()) {
                val vehicles = pl.busowi.core.realtime.VehiclePositionsParser.parse(File(vehiclesFile).readBytes())
                val trips = repository.vehicleTrips(vehicles.vehicles.mapNotNull { it.realtimeTripId }, listOf(info.firstDate, info.firstDate.minusDays(1)))
                println("Vehicles ${vehicles.vehicles.size}, matched ${trips.size}, sample ${vehicles.vehicles.take(2).map { "${it.lat},${it.lon} ${trips[it.realtimeTripId]?.summary?.route?.shortName}" }}")
            }
            val planner = JourneyPlanner(repository, stops)
            val loadMillis = measureTimeMillis { planner.connectionsFor(info.firstDate) }
            val origin = search.search("gliwice centrum przesiadkowe").first()
            val target = search.search("sosnowiec dworzec pkp").first()
            lateinit var journeys: List<pl.busowi.core.routing.Journey>
            val planMillis = measureTimeMillis { journeys = planner.plan(origin.stopIds, target.stopIds, now) }
            val arriveBy = planner.planArrivingBy(origin.stopIds, target.stopIds, now.plusSeconds(3600))
            println("Arrive by ${now.plusSeconds(3600)}: ${arriveBy.map { "${it.departure}->${it.arrival} rides ${it.rides.size}" }}")
            println("Connections ${planner.connectionsFor(info.firstDate).size} loaded in $loadMillis ms; planned in $planMillis ms")
            journeys.forEach { journey ->
                println(journey.legs.joinToString(" | ") { leg ->
                    when (leg) {
                        is pl.busowi.core.routing.RideLeg -> "${leg.route.shortName} ${leg.from.name} ${leg.departure} -> ${leg.to.name} ${leg.arrival}"
                        is pl.busowi.core.routing.WalkLeg -> "walk ${leg.from.name} -> ${leg.to.name}"
                    }
                })
            }
            assumeTrue(journeys.isNotEmpty())
        }
    }

    @Test
    fun stopBoardRowsHaveUniqueKeysOnTheRealPackage() {
        assumeTrue(packagePath.isNotEmpty())
        JdbcSqlDatabase.open(packagePath).use { database ->
            val repository = TimetableRepository(database)
            val dayStart = instantOf(busyDay(repository), 0)
            var stopKeyDuplicates = 0
            var omitted = 0
            StopSearch(repository.stops()).groups.forEach { group ->
                val window = repository.departureWindow(
                    group.stopIds, dayStart, dayStart.plusSeconds(12 * 3600), dayStart.plusSeconds(24 * 3600), rowsPerSide = 2000,
                )
                val rows = window.departures
                assertEquals(group.name, rows.size, rows.map { it.listKey }.toSet().size)
                stopKeyDuplicates += rows.size - rows.map { "${it.tripId}-${it.serviceDate}-${it.stopId}" }.toSet().size
                if (window.earlierOmitted || window.laterOmitted) omitted++
            }
            println("Rows that shared a trip, date and stop: $stopKeyDuplicates; groups with omitted rows: $omitted")
        }
    }

    @Test
    fun largeBoardKeepsUpcomingDeparturesOnTheRealPackage() {
        assumeTrue(packagePath.isNotEmpty())
        JdbcSqlDatabase.open(packagePath).use { database ->
            val repository = TimetableRepository(database)
            val group = StopSearch(repository.stops()).search("katowice sokolska").first()
            val pivot = instantOf(busyDay(repository), 17 * 3600)
            listOf(0 to 1, 3 to 1, 0 to 2, 0 to 3, 24 to 8).forEach { (earlierHours, windows) ->
                val end = pivot.plusSeconds(windows * 3 * 3600L)
                lateinit var window: DepartureWindow
                val millis = measureTimeMillis {
                    window = repository.departureWindow(group.stopIds, pivot.minusSeconds(earlierHours * 3600L), pivot, end)
                }
                println(
                    "Sokolska -$earlierHours h +${windows * 3} h: ${window.departures.size} rows, last ${window.departures.last().instant()}, " +
                        "omitted ${window.earlierOmitted} ${window.laterOmitted}, $millis ms",
                )
                assertTrue(window.laterOmitted || window.departures.last().instant() > end.minusSeconds(1800))
            }
        }
    }

    @Test
    fun findsNightAndMorningJourneysFromTheEveningOnTheRealPackage() {
        assumeTrue(packagePath.isNotEmpty())
        JdbcSqlDatabase.open(packagePath).use { database ->
            val repository = TimetableRepository(database)
            val stops = repository.stops()
            val search = StopSearch(stops)
            val planner = JourneyPlanner(repository, stops)
            val day = busyDay(repository)
            val origins = search.search("gliwice centrum przesiadkowe").first().stopIds
            val targets = search.search("sosnowiec dworzec pkp").first().stopIds
            val nextDayFirst = planner.plan(origins, targets, instantOf(day.plusDays(1), 60)).first()
            listOf(17 * 3600, 18 * 3600, 23 * 3600, 23 * 3600 + 1800, 23 * 3600 + 3000).forEach { seconds ->
                lateinit var journeys: List<Journey>
                val firstMillis = measureTimeMillis { planner.plan(origins, targets, instantOf(day, seconds)) }
                val millis = measureTimeMillis { journeys = planner.plan(origins, targets, instantOf(day, seconds)) }
                println("Depart ${clock(seconds)}: ${journeys.map { clock(secondsOf(day, it.departure)) + "->" + clock(secondsOf(day, it.arrival)) }}, first $firstMillis ms, then $millis ms")
                assertTrue(journeys.isNotEmpty())
                if (seconds >= 23 * 3600) assertTrue(journeys.any { it.departure == nextDayFirst.departure && it.arrival == nextDayFirst.arrival })
            }
        }
    }

    @Test
    fun earlierJourneysLeaveNoGapOnTheRealPackage() {
        assumeTrue(packagePath.isNotEmpty())
        JdbcSqlDatabase.open(packagePath).use { database ->
            val repository = TimetableRepository(database)
            val stops = repository.stops()
            val search = StopSearch(stops)
            val planner = JourneyPlanner(repository, stops)
            val day = busyDay(repository)
            val before = instantOf(day, 17 * 3600)
            listOf(
                "katowice plac wolnosci" to "katowice rynek",
                "gliwice centrum przesiadkowe" to "zabrze goethego",
                "gliwice centrum przesiadkowe" to "sosnowiec dworzec pkp",
            ).forEach { (from, to) ->
                val origins = search.search(from).first().stopIds
                val targets = search.search(to).first().stopIds
                planner.planEarlier(origins, targets, before)
                lateinit var earlier: List<Journey>
                val millis = measureTimeMillis { earlier = planner.planEarlier(origins, targets, before) }
                println("Before 17:00 $from -> $to: ${earlier.map { clock(secondsOf(day, it.departure)) + "->" + clock(secondsOf(day, it.arrival)) }} in $millis ms")
                val gapStart = earlier.last().departure.plusSeconds(1)
                val missed = generateSequence(gapStart) { it.plusSeconds(60) }.takeWhile { it < before }
                    .flatMap { planner.plan(origins, targets, it, alternatives = 1) }
                    .filter { it.rides.isNotEmpty() && it.departure < before && it.departure >= gapStart }
                    .toList()
                assertEquals("$from -> $to", emptyList<Journey>(), missed)
            }
        }
    }

    @Test
    fun tripKeysFindTheSameTripsInAnOlderRealPackage() {
        val olderPath = System.getenv("BUSOWI_OLDER_PACKAGE").orEmpty()
        assumeTrue(packagePath.isNotEmpty() && olderPath.isNotEmpty())
        JdbcSqlDatabase.open(packagePath).use { database ->
            JdbcSqlDatabase.open(olderPath).use { olderDatabase ->
                val repository = TimetableRepository(database)
                val older = TimetableRepository(olderDatabase)
                val day = busyDay(repository)
                var checked = 0
                var renumbered = 0
                StopSearch(older.stops()).groups.filterIndexed { index, _ -> index % 40 == 0 }.forEach { group ->
                    older.departuresBetween(group.stopIds, instantOf(day, 0), instantOf(day, 24 * 3600), 5).forEach { departure ->
                        val opened = older.tripDetails(departure.tripKey, departure.serviceDate)!!
                        assertEquals(departure.tripId, opened.tripId)
                        val shown = repository.tripDetails(departure.tripKey, departure.serviceDate)!!
                        assertEquals(opened.stops.map { it.stop.key to it.departureSeconds }, shown.stops.map { it.stop.key to it.departureSeconds })
                        checked++
                        if (opened.tripId != shown.tripId) renumbered++
                    }
                }
                println("Trips checked in both packages: $checked, with another number: $renumbered")
                assertTrue(checked > 100)
            }
        }
    }

    @Test
    fun arriveByMatchesAFullScanOnTheRealPackage() {
        assumeTrue(packagePath.isNotEmpty())
        JdbcSqlDatabase.open(packagePath).use { database ->
            val repository = TimetableRepository(database)
            val stops = repository.stops()
            val search = StopSearch(stops)
            val planner = JourneyPlanner(repository, stops)
            val footpaths = Footpaths.build(stops)
            val day = busyDay(repository)
            val pairs = listOf(
                "katowice plac wolnosci" to "katowice rynek",
                "katowice sokolska" to "katowice dworzec",
                "katowice dworzec" to "katowice rynek",
                "gliwice centrum przesiadkowe" to "sosnowiec dworzec pkp",
                "gliwice centrum przesiadkowe" to "zabrze goethego",
                "tychy dworzec pkp" to "bytom dworzec",
            )
            listOf(17 * 3600, 30 * 60, 9 * 3600).forEach { deadline ->
                val evening = if (deadline < 8 * 3600) 6 * 3600 else 0
                val loadMillis = measureTimeMillis { planner.connectionsFor(day, evening) }
                val table = planner.connectionsFor(day, evening)
                println("Deadline $deadline: ${table.size} connections, load $loadMillis ms")
                pairs.forEach { (from, to) ->
                    val origins = search.search(from).first().stopIds
                    val targets = search.search(to).first().stopIds
                    lateinit var found: List<Journey>
                    val times = List(3) { measureTimeMillis { found = planner.planArrivingBy(origins, targets, instantOf(day, deadline)) } }
                    val planMillis = List(3) { measureTimeMillis { planner.plan(origins, targets, instantOf(day, deadline)) } }
                    val router = ConnectionScanRouter(table, footpaths, stops.maxOf { it.id } + 1)
                    val latest = router.latestDeparture(origins, targets, deadline)
                    val actual = found.map { FoundJourney(secondsOf(day, it.departure), secondsOf(day, it.arrival), it.rides.size) }
                    println("  $from -> $to: ${actual.map { clock(it.departure) + "->" + clock(it.arrival) + "/" + it.rides }} arrive-by $times ms, plan $planMillis ms")
                    if (latest == null) assertTrue(actual.isEmpty())
                    else assertEquals("$from -> $to", fullScan(table, router, footpaths, origins, targets, latest, deadline), actual)
                }
            }
        }
    }

    private fun fullScan(
        table: ConnectionTable,
        router: ConnectionScanRouter,
        footpaths: Footpaths,
        origins: Set<Int>,
        targets: Set<Int>,
        latest: Int,
        deadline: Int,
    ): List<FoundJourney> {
        val walkToStop = HashMap<Int, MutableSet<Int>>()
        origins.forEach { origin ->
            walkToStop.getOrPut(origin) { HashSet() }.add(0)
            footpaths.forEachFrom(origin) { neighbour, walk -> walkToStop.getOrPut(neighbour) { HashSet() }.add(walk) }
        }
        val departures = (0 until table.size).flatMap { connection ->
            walkToStop[table.departureStop[connection]].orEmpty().map { table.departureTime[connection] - it }
        }.filter { it in latest - 3600..deadline }.distinct()
        val walk = router.shortestWalk(origins, targets)?.let { FoundJourney(deadline - it.seconds, deadline, 0) }
        val all = departures.flatMap { departure ->
            router.rideJourneys(origins, targets, departure, deadline).map { raw ->
                val firstRide = raw.legs.indexOfFirst { it is RawLeg.Ride }
                val walked = raw.legs.take(firstRide).sumOf { (it as RawLeg.Walk).seconds }
                FoundJourney(table.departureTime[raw.firstRide!!.enterConnection] - walked, raw.arrivalSeconds, raw.rides)
            }
        }.filter { walk == null || it.arrival - it.departure < walk.arrival - walk.departure }.plus(listOfNotNull(walk)).distinct()
        return all.filter { journey ->
            all.none { it != journey && it.departure >= journey.departure && it.arrival <= journey.arrival && it.rides <= journey.rides }
        }.sortedWith(compareBy({ it.departure }, { it.arrival })).takeLast(4)
    }

    private fun busyDay(repository: TimetableRepository): LocalDate =
        generateSequence(repository.packageInfo().firstDate) { it.plusDays(1) }.drop(1).first { it.dayOfWeek == DayOfWeek.MONDAY }

    private fun secondsOf(day: LocalDate, instant: Instant) = secondsSinceServiceDayStart(day, instant)

    private fun clock(seconds: Int) = "%d:%02d:%02d".format(seconds.floorDiv(3600), seconds.mod(3600) / 60, seconds.mod(60))
}
