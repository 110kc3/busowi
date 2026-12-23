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
import java.time.LocalDate

class DepartAtNightTest {
    private val farApart = listOf(50.0 to 19.0, 50.1 to 19.0, 50.2 to 19.0)
    private val tuesday = MONDAY.plusDays(1)

    private fun plannerFor(network: SmallNetwork): JourneyPlanner {
        val repository = TimetableRepository(network.database())
        return JourneyPlanner(repository, repository.stops())
    }

    private fun Journey.times() = departure to arrival

    @Test
    fun findsATripOfTheNextServiceDay() {
        val planner = plannerFor(
            SmallNetwork(farApart).trip(Call(0, clockSeconds(0, 43)), Call(1, clockSeconds(1, 10)), dates = listOf(tuesday)),
        )
        listOf(at(18, 0), at(23, 0), at(23, 30), at(23, 50)).forEach { departure ->
            val journey = planner.plan(setOf(0), setOf(1), departure).single()
            assertEquals(at(0, 43, tuesday) to at(1, 10, tuesday), journey.times())
            assertEquals(listOf(tuesday), journey.rides.map { it.serviceDate })
        }
    }

    @Test
    fun changesFromAnEveningTripToATripOfTheNextServiceDay() {
        val planner = plannerFor(
            SmallNetwork(farApart)
                .trip(Call(0, clockSeconds(23, 40)), Call(1, clockSeconds(24, 5)))
                .trip(Call(1, clockSeconds(0, 10)), Call(2, clockSeconds(0, 30)), dates = listOf(tuesday)),
        )
        val journey = planner.plan(setOf(0), setOf(2), at(23, 30)).single()
        assertEquals(at(23, 40) to at(0, 30, tuesday), journey.times())
        assertEquals(listOf(MONDAY, tuesday), journey.rides.map { it.serviceDate })
    }

    @Test
    fun listsTheLastEveningTripBeforeTheNightTrips() {
        val network = SmallNetwork(farApart)
            .trip(Call(0, clockSeconds(23, 45)), Call(1, clockSeconds(24, 0)))
            .trip(Call(0, clockSeconds(24, 20)), Call(1, clockSeconds(24, 35)))
            .trip(Call(0, clockSeconds(0, 50)), Call(1, clockSeconds(1, 5)), dates = listOf(MONDAY, tuesday))
        val journeys = plannerFor(network).plan(setOf(0), setOf(1), at(23, 30))
        assertEquals(listOf(at(23, 45), at(0, 20, tuesday), at(0, 50, tuesday)), journeys.map { it.departure })
    }

    @Test
    fun givesTheSameNightTripBeforeAndAfterMidnight() {
        val planner = plannerFor(
            SmallNetwork(farApart).trip(Call(0, clockSeconds(0, 43)), Call(1, clockSeconds(1, 10)), dates = listOf(tuesday)),
        )
        val beforeMidnight = planner.plan(setOf(0), setOf(1), at(23, 59))
        assertEquals(planner.plan(setOf(0), setOf(1), at(0, 1, tuesday)), beforeMidnight)
        assertEquals(1, beforeMidnight.size)
    }

    @Test
    fun showsTheTimetableClockForNightTripsWhenDaylightSavingChanges() {
        listOf(LocalDate.of(2027, 3, 28), LocalDate.of(2027, 10, 31)).forEach { changeDay ->
            val departure = clockSeconds(4, 30)
            val planner = plannerFor(
                SmallNetwork(farApart).trip(Call(0, departure), Call(1, departure + 600), dates = listOf(changeDay)),
            )
            val journey = planner.plan(setOf(0), setOf(1), at(23, 30, changeDay.minusDays(1))).single()
            assertEquals(instantOf(changeDay, departure) to instantOf(changeDay, departure + 600), journey.times())
        }
    }

    @Test
    fun returnsNothingWhenNoTripRunsInTheEveningOrTheNextMorning() {
        val planner = plannerFor(
            SmallNetwork(farApart).trip(Call(0, clockSeconds(12, 0)), Call(1, clockSeconds(12, 10)), dates = listOf(MONDAY, tuesday)),
        )
        assertTrue(planner.plan(setOf(0), setOf(1), at(23, 30)).isEmpty())
    }
}
