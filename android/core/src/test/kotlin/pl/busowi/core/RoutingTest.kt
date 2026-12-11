package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.busowi.core.Fixtures.ALPHA
import pl.busowi.core.Fixtures.BETA
import pl.busowi.core.Fixtures.BETA_PLATFORM_TWO
import pl.busowi.core.Fixtures.DELTA
import pl.busowi.core.Fixtures.GAMMA
import pl.busowi.core.Fixtures.at
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.routing.JourneyPlanner
import pl.busowi.core.routing.RideLeg
import pl.busowi.core.routing.WalkLeg

class RoutingTest {
    private val repository = TimetableRepository(Fixtures.network())
    private val planner = JourneyPlanner(repository, repository.stops())

    @Test
    fun findsTransferWithWalkBetweenPlatforms() {
        val journey = planner.plan(setOf(ALPHA), setOf(DELTA), at(7, 55)).first()
        assertEquals(listOf(RideLeg::class, WalkLeg::class, RideLeg::class), journey.legs.map { it::class })
        assertEquals(listOf("10", "20"), journey.rides.map { it.route.shortName })
        assertEquals(at(8, 0), journey.departure)
        assertEquals(at(8, 17), journey.arrival)
        assertEquals("1_100", journey.rides.first().realtimeTripId)
        assertEquals(BETA_PLATFORM_TWO, journey.rides.last().from.id)
    }

    @Test
    fun offersLaterAlternatives() {
        val journeys = planner.plan(setOf(ALPHA), setOf(GAMMA), at(7, 55))
        assertEquals(listOf(at(8, 0), at(9, 0), at(1, 30, Fixtures.MONDAY.plusDays(1))), journeys.map { it.departure })
    }

    @Test
    fun returnsWalkOnlyJourneyForNearbyStops() {
        val journey = planner.plan(setOf(BETA), setOf(BETA_PLATFORM_TWO), at(7, 55)).single()
        assertTrue(journey.legs.single() is WalkLeg)
    }

    @Test
    fun returnsNothingWhenUnreachable() {
        assertTrue(planner.plan(setOf(DELTA), setOf(ALPHA), at(7, 55)).isEmpty())
    }

    @Test
    fun arriveByReturnsTheLatestJourneyBeforeTheDeadline() {
        val journeys = planner.planArrivingBy(setOf(ALPHA), setOf(GAMMA), at(9, 30))
        assertEquals(at(9, 0), journeys.last().departure)
        assertTrue(journeys.all { it.arrival <= at(9, 30) })
        assertEquals(at(1, 30), planner.planArrivingBy(setOf(ALPHA), setOf(GAMMA), at(8, 5)).last().departure)
    }

    @Test
    fun dominatedJourneysAreDropped() {
        val journeys = planner.plan(setOf(ALPHA), setOf(DELTA), at(7, 55))
        journeys.forEach { journey ->
            assertTrue(journeys.none { other ->
                other !== journey && other.departure >= journey.departure && other.arrival <= journey.arrival &&
                    other.rides.size < journey.rides.size
            })
        }
    }
}
