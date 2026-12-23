package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.busowi.core.Fixtures.ALPHA
import pl.busowi.core.Fixtures.BETA
import pl.busowi.core.Fixtures.DELTA
import pl.busowi.core.Fixtures.MONDAY
import pl.busowi.core.Fixtures.at
import pl.busowi.core.data.RouteVariant
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.data.TripDetails
import pl.busowi.core.data.TripKey
import pl.busowi.core.data.indexToShow
import pl.busowi.core.navigation.Screen
import pl.busowi.core.routing.JourneyPlanner
import pl.busowi.core.search.RouteCatalog
import pl.busowi.core.search.StopSearch

class TimetableUpdateTest {
    private val before = TimetableRepository(Fixtures.network())
    private val updatedDatabase = Fixtures.network().apply { renumberIds() }
    private val after = TimetableRepository(updatedDatabase)

    private fun JdbcSqlDatabase.renumberIds() {
        listOf(
            "trips" to listOf("trips.id", "trip_realtime.trip"),
            "routes" to listOf("routes.id", "trips.route"),
            "stops" to listOf("stops.id", "pattern_stops.stop"),
        ).forEach { (table, columns) ->
            val highest = TimetableIds(this).highest(table)
            columns.forEach { column ->
                val (owner, name) = column.split('.')
                execute("update $owner set $name = -1 - $name")
                execute("update $owner set $name = $highest + 1 + $name")
            }
        }
    }

    private class TimetableIds(private val database: JdbcSqlDatabase) {
        fun highest(table: String): Int {
            var found = 0
            database.forEachRow("select max(id) from $table") { found = it.int(0) }
            return found
        }
    }

    private fun restored(screen: Screen): Screen = Screen.decode(screen.encode())!!

    private fun TripDetails.description() =
        listOf(route, headsign, realtimeTripId, stops.map { listOf(it.sequence, it.stop.name, it.stop.code, it.departureSeconds) })

    @Test
    fun aTripOpenedBeforeAnUpdateShowsTheSameTripAfterIt() {
        (0..3).forEach { id ->
            val opened = before.tripDetails(id, MONDAY)!!
            val screen = restored(Screen.Trip(opened.key, MONDAY, 1)) as Screen.Trip
            val shown = after.tripDetails(screen.trip, screen.serviceDate)!!
            assertEquals(opened.description(), shown.description())
            assertNotEquals(opened.tripId, shown.tripId)
        }
    }

    @Test
    fun everyWayToOpenATripGivesTheSameKey() {
        val key = before.tripDetails(0, MONDAY)!!.key
        assertEquals(TripKey("r10", "10/1", 8 * 3600, "Gamma"), key)
        val planner = JourneyPlanner(before, before.stops())
        assertEquals(key, before.departures(setOf(ALPHA), at(7, 55)).first().tripKey)
        assertEquals(key, planner.plan(setOf(ALPHA), setOf(DELTA), at(7, 55)).first().rides.first().tripKey)
        assertEquals(key, before.vehicleTrips(listOf("1_100"), listOf(MONDAY)).getValue("1_100").summary.key)
    }

    @Test
    fun aTripThatTheUpdateRemovedIsNotReplacedByAnother() {
        val key = before.tripDetails(0, MONDAY)!!.key
        updatedDatabase.execute("update trips set start_time = start_time + 60 where short_name = '10/1'")
        assertNull(after.tripDetails(key, MONDAY))
        assertNull(before.tripDetails(key, MONDAY.plusDays(5)))
    }

    @Test
    fun aKeyThatFitsTwoTripsShowsNone() {
        val key = before.tripDetails(0, MONDAY)!!.key
        updatedDatabase.execute("insert into trips select 50, pattern, route, calendar, headsign, short_name, direction, wheelchair, start_time from trips where short_name = '10/1'")
        assertNull(after.tripDetails(key, MONDAY))
    }

    @Test
    fun lineAndTimetableScreensKeepTheirLineAndStop() {
        val oldRoute = RouteCatalog(before.routes()).search("10").single()
        val oldStop = StopSearch(before.stops()).group("Beta")!!.stops.first()
        val line = restored(Screen.Line(oldRoute.key)) as Screen.Line
        val timetable = restored(Screen.LineTimetable(oldRoute.key, oldStop.key)) as Screen.LineTimetable
        val newRoute = RouteCatalog(after.routes()).route(line.routeKey)!!
        val newStop = StopSearch(after.stops()).stop(timetable.stopKey)!!
        assertEquals("10" to "Beta", newRoute.style.shortName to newStop.name)
        assertNotEquals(oldRoute.id to BETA, newRoute.id to newStop.id)
        assertEquals(
            before.routeDeparturesOn(oldRoute.id, oldStop.id, MONDAY).map { it.tripKey to it.departureSeconds },
            after.routeDeparturesOn(newRoute.id, newStop.id, MONDAY).map { it.tripKey to it.departureSeconds },
        )
        assertNull(RouteCatalog(after.routes()).route("removed"))
        assertNull(StopSearch(after.stops()).stop("removed"))
    }

    @Test
    fun theChosenVariantIsKeptWhenTheOrderChanges() {
        val stops = before.stops()
        val there = RouteVariant(0, 0, "Delta", 9, stops)
        val back = RouteVariant(1, 1, "Alpha", 5, stops.reversed())
        val shortened = RouteVariant(2, 0, "Gamma", 2, stops.dropLast(1))
        assertEquals(2, listOf(there, back, shortened).indexToShow(shortened.key, null))
        assertEquals(0, listOf(shortened.copy(pattern = 7, tripCount = 12), there, back).indexToShow(shortened.key, null))
        assertEquals(0, listOf(there, back).indexToShow(shortened.key, null))
        assertEquals(1, listOf(shortened, there).indexToShow(null, stops.last().key))
        assertEquals(0, emptyList<RouteVariant>().indexToShow(there.key, null))
    }

    @Test
    fun everyScreenSurvivesSavingAndRestoring() {
        val trip = TripKey("r|1", "A 1/%7C", 18_360, "Łabędy | pętla + 5%")
        listOf(
            Screen.StopBoard("Rynek | A"), Screen.StopMap("Żory+1"), Screen.Nearby,
            Screen.Trip(trip, MONDAY, 0), Screen.Trip(trip, MONDAY, null), Screen.TripMap(trip, MONDAY),
            Screen.Line("r|1"), Screen.Line("r1", "s1"), Screen.LineTimetable("r1", "s|1"),
        ).forEach { assertEquals(it, restored(it)) }
    }

    @Test
    fun screensSavedWithPackageNumbersAreDropped() {
        listOf("trip|12|20801|3", "line|5|-1", "timetable|5|7", "tripmap|12|20801", "trip-key|x", "").forEach {
            assertNull(it, Screen.decode(it))
        }
        assertEquals(Screen.StopBoard("Rynek"), Screen.decode("stop|Rynek"))
    }
}
