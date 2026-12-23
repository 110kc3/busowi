package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.busowi.core.Fixtures.ALPHA
import pl.busowi.core.Fixtures.BETA
import pl.busowi.core.Fixtures.MONDAY
import pl.busowi.core.Fixtures.at
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.data.byServiceHour
import pl.busowi.core.data.instant
import pl.busowi.core.realtime.LiveBoard
import pl.busowi.core.realtime.LiveStatus
import pl.busowi.core.realtime.LiveTrip
import pl.busowi.core.realtime.RealtimeSnapshot
import pl.busowi.core.realtime.StopTimeUpdate
import pl.busowi.core.realtime.TripUpdate
import pl.busowi.core.search.RouteCatalog
import pl.busowi.core.search.StopSearch

class BrowsingTest {
    private val repository = TimetableRepository(Fixtures.network())

    @Test
    fun departuresBetweenCoversPastAndFutureWindows() {
        val past = repository.departuresBetween(setOf(ALPHA), at(7, 0), at(8, 30), limit = 100)
        assertEquals(listOf(at(8, 0)), past.map { it.instant() })
        val later = repository.departuresBetween(setOf(ALPHA), at(8, 30), at(23, 59), limit = 100)
        assertEquals(listOf(at(9, 0)), later.map { it.instant() })
    }

    @Test
    fun keepPastShowsDepartedServicesOnTheBoard() {
        val departures = repository.departuresBetween(setOf(ALPHA), at(7, 0), at(10, 0), limit = 100)
        assertEquals(1, LiveBoard.build(departures, null, at(8, 30)).size)
        assertEquals(2, LiveBoard.build(departures, null, at(8, 30), keepPast = true).size)
    }

    @Test
    fun tripDetailsListEveryStopWithTimes() {
        val trip = repository.tripDetails(0, MONDAY)!!
        assertEquals("10", trip.route.shortName)
        assertEquals("1_100", trip.realtimeTripId)
        assertEquals(listOf("Alpha", "Beta", "Gamma"), trip.stops.map { it.stop.name })
        assertEquals(8 * 3600 + 300, trip.stops[1].departureSeconds)
        assertNull(repository.tripDetails(99, MONDAY))
    }

    @Test
    fun liveTripMarksPassedStopsAndAppliesDelays() {
        val trip = repository.tripDetails(0, MONDAY)!!
        val snapshot = RealtimeSnapshot(
            at(8, 4),
            mapOf("1_100" to TripUpdate("1_100", false, null, listOf(StopTimeUpdate(1, 120, 120, false, false)))),
        )
        val stops = LiveTrip.build(trip, snapshot, at(8, 4))
        assertTrue(stops[0].passed)
        assertFalse(stops[1].passed)
        assertEquals(LiveStatus.Live(120), stops[1].status)
        assertEquals(at(8, 7), stops[1].expectedDeparture)
        assertEquals(1, LiveTrip.nextStopIndex(stops))
    }

    private fun liveTripWith(now: java.time.Instant, vararg updates: StopTimeUpdate) = LiveTrip.build(
        repository.tripDetails(0, MONDAY)!!,
        RealtimeSnapshot(now, mapOf("1_100" to TripUpdate("1_100", false, null, updates.toList()))),
        now,
    )

    private val skippedSecondStop = StopTimeUpdate(1, null, null, skipped = true, noData = false)

    @Test
    fun skippedStopOfALateTripDoesNotMarkEarlierStopsAsPassed() {
        val stops = liveTripWith(at(8, 6), StopTimeUpdate(0, 1200, 1200, false, false), skippedSecondStop)
        assertEquals(listOf(false, false, false), stops.map { it.passed })
        assertEquals(at(8, 20), stops[0].expectedDeparture)
        assertEquals(LiveStatus.Skipped, stops[1].status)
    }

    @Test
    fun skippedStopIsPassedWithTheTripAndIsNeverTheNextStop() {
        val updates = arrayOf(StopTimeUpdate(0, 1200, 1200, false, false), skippedSecondStop)
        val beforeSkippedStop = liveTripWith(at(8, 22), *updates)
        assertEquals(listOf(true, false, false), beforeSkippedStop.map { it.passed })
        assertEquals(2, LiveTrip.nextStopIndex(beforeSkippedStop))
        assertEquals(listOf(true, true, false), liveTripWith(at(8, 26), *updates).map { it.passed })
    }

    @Test
    fun announcedSkipAloneDoesNotMeanThatTheTripHasLeft() {
        val stops = liveTripWith(at(7, 50), skippedSecondStop)
        assertEquals(listOf(LiveStatus.Scheduled, LiveStatus.Skipped, LiveStatus.Scheduled), stops.map { it.status })
        assertEquals(listOf(false, false, false), stops.map { it.passed })
    }

    @Test
    fun lineTimetableKeepsTheNextNightAfterTheEvening() {
        val departures = repository.routeDeparturesOn(0, BETA, MONDAY)
        val earlyMorning = departures.first().copy(departureSeconds = 3600 + 600)
        val hours = (listOf(earlyMorning) + departures).byServiceHour()
        assertEquals(listOf(1, 8, 9, 25), hours.map { it.serviceHour })
        assertEquals(listOf(false, false, false, true), hours.map { it.isNextDay })
        assertEquals(listOf(at(1, 35, MONDAY.plusDays(1))), hours.last().departures.map { it.instant() })
    }

    @Test
    fun routeTimetableAndVariants() {
        val departures = repository.routeDeparturesOn(0, BETA, MONDAY)
        assertEquals(listOf(at(8, 5), at(9, 5), at(1, 35, MONDAY.plusDays(1))), departures.map { it.instant() })
        val variants = repository.routeVariants(0)
        assertEquals(1, variants.size)
        assertEquals(3, variants.single().tripCount)
        assertEquals(listOf("Alpha", "Beta", "Gamma"), variants.single().stops.map { it.name })
    }

    @Test
    fun routeCatalogSortsNaturallyAndSearchesByPrefix() {
        val catalog = RouteCatalog(repository.routes())
        assertEquals(listOf("20", "10"), catalog.all.map { it.style.shortName })
        assertEquals(listOf("10"), catalog.search("1").map { it.style.shortName })
    }

    @Test
    fun nearbyGroupsAreSortedByDistance() {
        val search = StopSearch(repository.stops())
        val nearby = search.nearby(50.2601, 19.0)
        assertEquals("Beta", nearby.first().group.name)
        assertTrue(nearby.first().metres < 30)
    }

    @Test
    fun stopLinesListRoutesServingAStop() {
        val lines = pl.busowi.core.data.StopLines(repository)
        assertEquals(listOf("10"), lines.linesAt(setOf(ALPHA)).map { it.shortName })
        assertEquals(listOf("20", "10"), lines.linesAt(setOf(BETA, Fixtures.BETA_PLATFORM_TWO)).map { it.shortName })
    }
}
