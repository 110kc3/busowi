package pl.busowi.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.realtime.LiveBoard
import pl.busowi.core.realtime.TripUpdatesParser
import pl.busowi.core.routing.JourneyPlanner
import pl.busowi.core.search.StopSearch
import pl.busowi.core.time.instantOf
import java.io.File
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
            val planner = JourneyPlanner(repository, stops)
            val loadMillis = measureTimeMillis { planner.connectionsFor(info.firstDate) }
            val origin = search.search("gliwice centrum przesiadkowe").first()
            val target = search.search("sosnowiec dworzec pkp").first()
            lateinit var journeys: List<pl.busowi.core.routing.Journey>
            val planMillis = measureTimeMillis { journeys = planner.plan(origin.stopIds, target.stopIds, now) }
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
}
