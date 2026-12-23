package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.busowi.core.Fixtures.at
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.data.instant

class StopBoardTest {
    private val positions = listOf(50.0 to 19.0, 50.1 to 19.0, 50.2 to 19.0)

    @Test
    fun loopTripThatCallsTwiceAtOnePlatformHasTwoListKeys() {
        val loop = SmallNetwork(positions).trip(
            Call(0, clockSeconds(8, 0)), Call(1, clockSeconds(8, 10)), Call(0, clockSeconds(8, 20)), Call(2, clockSeconds(8, 30)),
        )
        val board = TimetableRepository(loop.database()).departureWindow(setOf(0), at(7, 0), at(7, 0), at(10, 0)).departures
        assertEquals(listOf(at(8, 0), at(8, 20)), board.map { it.instant() })
        assertEquals(1, board.map { "${it.tripId}-${it.serviceDate}-${it.stopId}" }.distinct().size)
        assertEquals(2, board.map { it.listKey }.distinct().size)
    }

    @Test
    fun fullBoardKeepsTheRowsAroundTheChosenTimeAndReportsTheRest() {
        val network = SmallNetwork(positions)
        for (minute in 0 until 60) network.trip(Call(0, clockSeconds(8, minute)), Call(1, clockSeconds(9, minute)))
        val repository = TimetableRepository(network.database())
        val full = repository.departureWindow(setOf(0), at(8, 0), at(8, 30), at(9, 0), rowsPerSide = 10)
        assertEquals((20..39).map { at(8, it) }, full.departures.map { it.instant() })
        assertTrue(full.earlierOmitted)
        assertTrue(full.laterOmitted)
        val complete = repository.departureWindow(setOf(0), at(8, 0), at(8, 30), at(9, 0), rowsPerSide = 30)
        assertEquals(60, complete.departures.size)
        assertFalse(complete.earlierOmitted)
        assertFalse(complete.laterOmitted)
    }

    @Test
    fun longEarlierWindowStillShowsUpcomingDepartures() {
        val network = SmallNetwork(positions)
        for (minute in 0 until 1000) network.trip(Call(0, minute * 60), Call(1, minute * 60 + 600))
        val window = TimetableRepository(network.database()).departureWindow(setOf(0), at(0, 0), at(15, 0), at(16, 0))
        assertEquals(961, window.departures.size)
        assertEquals(at(16, 0), window.departures.last().instant())
    }
}
