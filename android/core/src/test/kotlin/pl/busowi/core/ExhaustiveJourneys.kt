package pl.busowi.core

import pl.busowi.core.data.Stop
import pl.busowi.core.routing.Footpaths
import pl.busowi.core.routing.MAX_RIDES
import pl.busowi.core.routing.TRANSFER_SLACK_SECONDS

data class FoundJourney(val departure: Int, val arrival: Int, val rides: Int)

class ExhaustiveJourneys(private val trips: List<List<Call>>, positions: List<Pair<Double, Double>>) {
    private val stops = positions.indices
    private val footpaths = Footpaths.build(positions.mapIndexed { id, (lat, lon) -> Stop(id, "Stop $id", "", lat, lon, "s$id") })

    private data class Candidate(val journey: FoundJourney, val lastConnectionDeparture: Int)

    fun walkSeconds(from: Int, to: Int): Int? {
        if (from == to) return 0
        var found: Int? = null
        footpaths.forEachFrom(from) { neighbour, seconds -> if (neighbour == to) found = seconds }
        return found
    }

    fun latestArrivingBy(origin: Int, target: Int, deadline: Int): List<FoundJourney> {
        val candidates = ArrayList<Candidate>()
        trips.indices.forEach { trip ->
            trips[trip].dropLast(1).forEachIndexed { index, call ->
                walkSeconds(origin, call.stop)?.let { walk ->
                    ride(trip, index, call.departure - walk, 1, target, candidates)
                }
            }
        }
        val inTime = candidates.filter { it.journey.arrival <= deadline }
        val latest = inTime.maxOfOrNull { it.journey.departure } ?: return emptyList()
        val scanned = inTime.filter { candidate ->
            val fastest = inTime.filter { it.journey.departure >= candidate.journey.departure }.minOf { it.journey.arrival }
            candidate.lastConnectionDeparture <= fastest + FEWER_RIDES_WINDOW_SECONDS
        }.map { it.journey }.distinct()
        return scanned
            .filter { journey -> scanned.none { it != journey && it.isAtLeastAsGoodAs(journey) } }
            .filter { it.departure >= latest - LOOKBACK_SECONDS }
            .sortedWith(compareBy({ it.departure }, { it.arrival }))
            .takeLast(4)
    }

    private fun ride(trip: Int, boarding: Int, departure: Int, rides: Int, target: Int, found: MutableList<Candidate>) {
        val calls = trips[trip]
        for (alighting in boarding + 1 until calls.size) {
            val arrival = calls[alighting].arrival
            val stop = calls[alighting].stop
            walkSeconds(stop, target)?.let { walk ->
                found.add(Candidate(FoundJourney(departure, arrival + walk, rides), calls[alighting - 1].departure))
            }
            if (rides == MAX_RIDES) continue
            stops.forEach { next ->
                val ready = arrival + TRANSFER_SLACK_SECONDS + (walkSeconds(stop, next) ?: return@forEach)
                trips.indices.filter { it != trip }.forEach { nextTrip ->
                    trips[nextTrip].dropLast(1).forEachIndexed { index, call ->
                        if (call.stop == next && call.departure >= ready) ride(nextTrip, index, departure, rides + 1, target, found)
                    }
                }
            }
        }
    }

    private fun FoundJourney.isAtLeastAsGoodAs(other: FoundJourney) =
        departure >= other.departure && arrival <= other.arrival && rides <= other.rides

    private companion object {
        const val FEWER_RIDES_WINDOW_SECONDS = 30 * 60
        const val LOOKBACK_SECONDS = 60 * 60
    }
}
