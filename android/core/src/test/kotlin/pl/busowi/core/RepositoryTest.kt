package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.busowi.core.Fixtures.ALPHA
import pl.busowi.core.Fixtures.GAMMA
import pl.busowi.core.Fixtures.MONDAY
import pl.busowi.core.Fixtures.at
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.data.instant
import java.time.LocalDate

class RepositoryTest {
    private val repository = TimetableRepository(Fixtures.network())

    @Test
    fun readsPackageInfo() {
        val info = repository.packageInfo()
        assertEquals(1, info.schemaVersion)
        assertEquals(LocalDate.of(2026, 12, 13), info.firstDate)
        assertEquals(MONDAY, info.lastDate)
    }

    @Test
    fun listsUpcomingDeparturesWithRealtimeIds() {
        val departures = repository.departures(setOf(ALPHA), at(7, 50))
        assertEquals(listOf(at(8, 0), at(9, 0)), departures.map { it.instant() })
        assertEquals("1_100", departures.first().realtimeTripId)
        assertEquals("10", departures.first().route.shortName)
        assertEquals("Gamma", departures.first().headsign)
    }

    @Test
    fun includesAfterMidnightTripsOfThePreviousServiceDay() {
        val departures = repository.departures(setOf(ALPHA), at(1, 20))
        assertEquals(MONDAY.minusDays(1), departures.first().serviceDate)
        assertEquals(at(1, 30), departures.first().instant())
    }

    @Test
    fun skipsFinalStopsWhereNobodyCanBoard() {
        assertTrue(repository.departures(setOf(GAMMA), at(7, 50)).isEmpty())
    }
}
