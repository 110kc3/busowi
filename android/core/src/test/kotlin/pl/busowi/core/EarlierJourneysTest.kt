package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.busowi.core.Fixtures.MONDAY
import pl.busowi.core.Fixtures.at
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.routing.JourneyPlanner
import java.time.Instant

class EarlierJourneysTest {
    private val farApart = listOf(50.0 to 19.0, 50.1 to 19.0, 50.2 to 19.0)
    private val tuesday = MONDAY.plusDays(1)

    private fun departuresBefore(network: SmallNetwork, before: Instant): List<Instant> {
        val repository = TimetableRepository(network.database())
        return JourneyPlanner(repository, repository.stops()).planEarlier(setOf(0), setOf(1), before).map { it.departure }
    }

    private fun ride(network: SmallNetwork, hour: Int, minute: Int, minutes: Int = 8) =
        network.trip(Call(0, clockSeconds(hour, minute)), Call(1, clockSeconds(hour, minute + minutes)))

    @Test
    fun showsTheJourneysJustBeforeTheFirstResult() {
        val network = SmallNetwork(farApart)
        for (minute in 0 until 120 step 2) ride(network, 15, minute)
        assertEquals(listOf(at(16, 34), at(16, 36), at(16, 38)), departuresBefore(network, at(16, 40)))
    }

    @Test
    fun looksBackNinetyMinutesWhenFewJourneysRun() {
        val network = SmallNetwork(farApart)
        ride(network, 15, 20)
        ride(network, 15, 40)
        ride(network, 16, 50)
        ride(network, 17, 0)
        assertEquals(listOf(at(15, 40), at(16, 50)), departuresBefore(network, at(17, 0)))
    }

    @Test
    fun leavesOutAJourneyThatALaterDepartureOvertakes() {
        val network = SmallNetwork(farApart)
        ride(network, 16, 30)
        ride(network, 16, 50, minutes = 40)
        ride(network, 17, 0)
        assertEquals(listOf(at(16, 30)), departuresBefore(network, at(17, 0)))
    }

    @Test
    fun crossesMidnight() {
        val network = SmallNetwork(farApart)
        ride(network, 23, 20)
        ride(network, 23, 50)
        ride(network, 24, 5)
        assertEquals(listOf(at(23, 20), at(23, 50), at(0, 5, tuesday)), departuresBefore(network, at(0, 30, tuesday)))
    }
}
