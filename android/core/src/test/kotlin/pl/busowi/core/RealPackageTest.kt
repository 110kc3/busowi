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
            val wide = repository.departuresBetween(rynek.stopIds, now.minusSeconds(3600), now.plusSeconds(6 * 3600))
            println("Rynek wide window departures ${wide.size}")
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
}
