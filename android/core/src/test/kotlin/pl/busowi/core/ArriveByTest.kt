package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.busowi.core.Fixtures.MONDAY
import pl.busowi.core.Fixtures.at
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.routing.Journey
import pl.busowi.core.routing.JourneyPlanner
import pl.busowi.core.time.instantOf
import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random

class ArriveByTest {
    private val farApart = listOf(50.0 to 19.0, 50.1 to 19.0, 50.2 to 19.0, 50.3 to 19.0)
    private val withNearbyPairs = listOf(
        50.0 to 19.0, 50.001 to 19.0, 50.1 to 19.0, 50.1012 to 19.0, 50.2 to 19.0, 50.3 to 19.0, 50.3015 to 19.0,
    )

    private fun plannerFor(network: SmallNetwork): JourneyPlanner {
        val repository = TimetableRepository(network.database())
        return JourneyPlanner(repository, repository.stops())
    }

    private fun Journey.times() = departure to arrival

    @Test
    fun findsAJourneyThatCrossesMidnight() {
        val planner = plannerFor(
            SmallNetwork(farApart).trip(Call(0, clockSeconds(23, 53)), Call(1, clockSeconds(24, 3))),
        )
        val tuesday = MONDAY.plusDays(1)
        val expected = listOf(at(23, 53) to at(0, 3, tuesday))
        assertEquals(expected, planner.planArrivingBy(setOf(0), setOf(1), at(0, 30, tuesday)).map { it.times() })
        assertEquals(expected, planner.plan(setOf(0), setOf(1), at(23, 50)).map { it.times() })
    }

    @Test
    fun changesFromAnEveningTripToATripOfTheNextServiceDay() {
        val tuesday = MONDAY.plusDays(1)
        val planner = plannerFor(
            SmallNetwork(farApart)
                .trip(Call(0, clockSeconds(23, 30)), Call(1, clockSeconds(23, 50)))
                .trip(Call(1, clockSeconds(0, 5)), Call(2, clockSeconds(0, 20)), dates = listOf(tuesday)),
        )
        val journey = planner.planArrivingBy(setOf(0), setOf(2), at(0, 30, tuesday)).single()
        assertEquals(at(23, 30) to at(0, 20, tuesday), journey.times())
        assertEquals(listOf(MONDAY, tuesday), journey.rides.map { it.serviceDate })
    }

    @Test
    fun findsAJourneyThatEndsBeforeMidnightForADeadlineAfterMidnight() {
        val planner = plannerFor(
            SmallNetwork(farApart).trip(Call(0, clockSeconds(21, 0)), Call(1, clockSeconds(21, 40))),
        )
        val journeys = planner.planArrivingBy(setOf(0), setOf(1), at(0, 10, MONDAY.plusDays(1)))
        assertEquals(listOf(at(21, 0) to at(21, 40)), journeys.map { it.times() })
    }

    @Test
    fun showsTheTimetableClockForNightTripsWhenDaylightSavingChanges() {
        listOf(LocalDate.of(2027, 3, 28), LocalDate.of(2027, 10, 31)).forEach { changeDay ->
            val previousDay = changeDay.minusDays(1)
            val departure = clockSeconds(23, 53)
            val arrival = clockSeconds(24, 3)
            val planner = plannerFor(
                SmallNetwork(farApart).trip(Call(0, departure), Call(1, arrival), dates = listOf(previousDay)),
            )
            val journeys = planner.planArrivingBy(setOf(0), setOf(1), at(0, 30, changeDay))
            assertEquals(
                listOf(instantOf(previousDay, departure) to instantOf(previousDay, arrival)),
                journeys.map { it.times() },
            )
        }
    }

    @Test
    fun offersTheLatestJourneysOnABusyRoute() {
        val network = SmallNetwork(farApart)
        for (minute in 0 until 60 step 2) {
            network.trip(Call(0, clockSeconds(16, minute)), Call(1, clockSeconds(16, minute) + 480))
        }
        val journeys = plannerFor(network).planArrivingBy(setOf(0), setOf(1), at(17, 0))
        assertEquals(listOf(at(16, 46), at(16, 48), at(16, 50), at(16, 52)), journeys.map { it.departure })
    }

    @Test
    fun keepsAJourneyWhoseFinalWalkEndsJustBeforeTheDeadline() {
        val network = SmallNetwork(withNearbyPairs).trip(Call(4, clockSeconds(7, 50)), Call(0, clockSeconds(8, 5)))
        val journey = plannerFor(network).planArrivingBy(setOf(4), setOf(1), at(8, 7)).single()
        assertEquals(at(8, 5), journey.legs.last().departure)
        assertEquals(journey, plannerFor(network).planArrivingBy(setOf(4), setOf(1), journey.arrival).single())
    }

    @Test
    fun startsAWalkOnlyJourneyAsLateAsTheDeadlineAllows() {
        val journey = plannerFor(SmallNetwork(withNearbyPairs)).planArrivingBy(setOf(0), setOf(1), at(8, 0)).single()
        assertEquals(at(8, 0), journey.arrival)
        assertEquals(0, journey.rides.size)
    }

    @Test
    fun matchesAnExhaustiveSearchOnRandomNetworks() {
        var comparedJourneys = 0
        repeat(400) { seed ->
            val random = Random(seed)
            val network = randomNetwork(random)
            val exhaustive = ExhaustiveJourneys(network.calls, withNearbyPairs)
            val planner = plannerFor(network)
            repeat(4) {
                val origin = random.nextInt(withNearbyPairs.size)
                val target = random.nextInt(withNearbyPairs.size)
                val deadline = clockSeconds(8, 40) + random.nextInt(80) * 60
                if (origin == target || exhaustive.walkSeconds(origin, target) != null) return@repeat
                val expected = exhaustive.latestArrivingBy(origin, target, deadline)
                val actual = planner.planArrivingBy(setOf(origin), setOf(target), instantOf(MONDAY, deadline))
                    .map { FoundJourney(secondsOf(it.departure), secondsOf(it.arrival), it.rides.size) }
                assertEquals("seed $seed, $origin to $target by $deadline", expected, actual)
                comparedJourneys += expected.size
            }
        }
        assertTrue("Only $comparedJourneys journeys compared", comparedJourneys > 500)
    }

    private fun secondsOf(instant: Instant) = (instant.epochSecond - instantOf(MONDAY, 0).epochSecond).toInt()

    private fun randomNetwork(random: Random): SmallNetwork {
        val network = SmallNetwork(withNearbyPairs)
        repeat(14) {
            var clock = clockSeconds(8, 0) + random.nextInt(90) * 60
            val stops = withNearbyPairs.indices.shuffled(random).take(2 + random.nextInt(3))
            network.trip(*stops.map { stop -> Call(stop, clock).also { clock += (2 + random.nextInt(9)) * 60 } }.toTypedArray())
        }
        return network
    }
}
