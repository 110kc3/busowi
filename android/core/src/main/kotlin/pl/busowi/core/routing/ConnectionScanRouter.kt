package pl.busowi.core.routing

private const val UNREACHED = Int.MAX_VALUE
private const val NOT_REACHABLE = Int.MIN_VALUE
private const val NONE = -1
private const val MAX_LEGS = 24
private const val FEWER_RIDES_WINDOW_SECONDS = 30 * 60

const val MAX_RIDES = 5
const val TRANSFER_SLACK_SECONDS = 60

sealed interface RawLeg {
    data class Ride(val enterConnection: Int, val exitConnection: Int) : RawLeg
    data class Walk(val fromStop: Int, val toStop: Int, val seconds: Int) : RawLeg
}

data class RawJourney(val legs: List<RawLeg>, val arrivalSeconds: Int) {
    val rides: Int get() = legs.count { it is RawLeg.Ride }
    val firstRide: RawLeg.Ride? get() = legs.firstOrNull { it is RawLeg.Ride } as RawLeg.Ride?
}

class ConnectionScanRouter(private val table: ConnectionTable, private val footpaths: Footpaths, private val stopCount: Int) {
    private val layers = MAX_RIDES + 1
    private val earliest = IntArray(layers * stopCount)
    private val enterConnection = IntArray(layers * stopCount)
    private val exitConnection = IntArray(layers * stopCount)
    private val walkFrom = IntArray(layers * stopCount)
    private val walkSeconds = IntArray(layers * stopCount)
    private val tripRides = IntArray(table.tripCount)
    private val tripEnter = IntArray(table.tripCount)
    private val latest = IntArray(stopCount)
    private val tripReachesTarget = BooleanArray(table.tripCount)

    private class Best(layers: Int) {
        val arrival = IntArray(layers) { UNREACHED }
        val target = IntArray(layers) { NONE }
        val enter = IntArray(layers) { NONE }
        val exit = IntArray(layers) { NONE }
        val walkFrom = IntArray(layers) { NONE }
        val walkSeconds = IntArray(layers)

        fun offer(rides: Int, arrival: Int, target: Int, enter: Int, exit: Int, walkFrom: Int, walkSeconds: Int) {
            if (arrival >= this.arrival[rides]) return
            this.arrival[rides] = arrival
            this.target[rides] = target
            this.enter[rides] = enter
            this.exit[rides] = exit
            this.walkFrom[rides] = walkFrom
            this.walkSeconds[rides] = walkSeconds
        }

        fun fastest(): Int = arrival.min()
    }

    private fun at(layer: Int, stop: Int) = layer * stopCount + stop

    fun earliestArrival(origins: Set<Int>, targets: Set<Int>, departureSeconds: Int): RawJourney? =
        journeys(origins, targets, departureSeconds).minByOrNull { it.arrivalSeconds }

    fun shortestWalk(origins: Set<Int>, targets: Set<Int>): RawLeg.Walk? {
        var shortest: RawLeg.Walk? = null
        origins.forEach { origin ->
            footpaths.forEachFrom(origin) { neighbour, walk ->
                if (neighbour in targets && walk < (shortest?.seconds ?: UNREACHED)) {
                    shortest = RawLeg.Walk(origin, neighbour, walk)
                }
            }
        }
        return shortest
    }

    fun rideJourneys(origins: Set<Int>, targets: Set<Int>, departureSeconds: Int, latestArrival: Int): List<RawJourney> =
        journeys(origins, targets, departureSeconds, latestArrival, includeWalkOnly = false)
            .filter { it.arrivalSeconds <= latestArrival }

    fun journeys(
        origins: Set<Int>,
        targets: Set<Int>,
        departureSeconds: Int,
        latestArrival: Int = UNREACHED,
        includeWalkOnly: Boolean = true,
    ): List<RawJourney> {
        if (origins.any { it in targets }) return emptyList()
        resetForward()
        val best = Best(layers)
        origins.forEach { earliest[at(0, it)] = departureSeconds }
        origins.forEach { origin ->
            footpaths.forEachFrom(origin) { neighbour, walk ->
                if (neighbour !in origins) relaxWalk(0, origin, neighbour, departureSeconds + walk, walk)
            }
        }
        if (includeWalkOnly) targets.forEach { target ->
            val index = at(0, target)
            if (earliest[index] != UNREACHED) {
                best.offer(0, earliest[index], target, NONE, NONE, walkFrom[index], walkSeconds[index])
            }
        }
        for (connection in table.firstDepartingAtOrAfter(departureSeconds) until table.size) {
            if (table.departureTime[connection] > latestArrival) break
            val fastest = best.fastest()
            if (fastest != UNREACHED && table.departureTime[connection] > fastest + FEWER_RIDES_WINDOW_SECONDS) break
            val trip = table.trip[connection]
            if (table.canBoard[connection]) tryBoard(trip, connection)
            val rides = tripRides[trip]
            if (rides == 0 || !table.canAlight[connection]) continue
            alight(connection, trip, rides, targets, best)
        }
        val journeys = ArrayList<RawJourney>()
        var previousArrival = UNREACHED
        for (rides in 0 until layers) {
            if (best.target[rides] == NONE || best.arrival[rides] >= previousArrival) continue
            val journey = reconstruct(rides, best, origins) ?: continue
            journeys.add(journey)
            previousArrival = best.arrival[rides]
        }
        return journeys
    }

    private fun tryBoard(trip: Int, connection: Int) {
        val stop = table.departureStop[connection]
        val departure = table.departureTime[connection]
        val current = tripRides[trip]
        val maxLayer = if (current == 0) MAX_RIDES - 1 else current - 2
        for (layer in 0..maxLayer) {
            if (earliest[at(layer, stop)] <= departure) {
                tripRides[trip] = layer + 1
                tripEnter[trip] = connection
                return
            }
        }
    }

    private fun alight(connection: Int, trip: Int, rides: Int, targets: Set<Int>, best: Best) {
        val stop = table.arrivalStop[connection]
        val arrival = table.arrivalTime[connection]
        val enter = tripEnter[trip]
        if (stop in targets) best.offer(rides, arrival, stop, enter, connection, NONE, 0)
        val ready = arrival + TRANSFER_SLACK_SECONDS
        val index = at(rides, stop)
        if (ready >= earliest[index]) return
        earliest[index] = ready
        enterConnection[index] = enter
        exitConnection[index] = connection
        walkFrom[index] = NONE
        footpaths.forEachFrom(stop) { neighbour, walk ->
            relaxWalk(rides, stop, neighbour, ready + walk, walk)
            if (neighbour in targets) best.offer(rides, arrival + walk, neighbour, enter, connection, stop, walk)
        }
    }

    private fun reconstruct(rides: Int, best: Best, origins: Set<Int>): RawJourney? {
        val legs = ArrayList<RawLeg>()
        var layer = rides
        var stop = best.target[rides]
        if (best.walkFrom[rides] != NONE) {
            legs.add(RawLeg.Walk(best.walkFrom[rides], stop, best.walkSeconds[rides]))
            stop = best.walkFrom[rides]
        }
        if (best.exit[rides] != NONE) {
            legs.add(RawLeg.Ride(best.enter[rides], best.exit[rides]))
            stop = table.departureStop[best.enter[rides]]
            layer -= 1
        }
        while (!(layer == 0 && stop in origins)) {
            if (legs.size >= MAX_LEGS || layer < 0) return null
            val index = at(layer, stop)
            when {
                walkFrom[index] != NONE -> {
                    legs.add(RawLeg.Walk(walkFrom[index], stop, walkSeconds[index]))
                    stop = walkFrom[index]
                }
                exitConnection[index] != NONE -> {
                    legs.add(RawLeg.Ride(enterConnection[index], exitConnection[index]))
                    stop = table.departureStop[enterConnection[index]]
                    layer -= 1
                }
                else -> return null
            }
        }
        return RawJourney(legs.reversed(), best.arrival[rides])
    }

    fun latestDeparture(origins: Set<Int>, targets: Set<Int>, arrivalDeadline: Int): Int? {
        latest.fill(NOT_REACHABLE)
        tripReachesTarget.fill(false)
        targets.forEach { target ->
            raiseLatest(target, arrivalDeadline + TRANSFER_SLACK_SECONDS)
            footpaths.forEachFrom(target) { neighbour, walk ->
                raiseLatest(neighbour, arrivalDeadline + TRANSFER_SLACK_SECONDS - walk)
            }
        }
        var bestOrigin = origins.maxOf { latest[it] }
        for (connection in table.firstDepartingAtOrAfter(arrivalDeadline + 1) - 1 downTo 0) {
            val departure = table.departureTime[connection]
            if (bestOrigin != NOT_REACHABLE && departure < bestOrigin) break
            val trip = table.trip[connection]
            if (!tripReachesTarget[trip] && table.canAlight[connection] &&
                table.arrivalTime[connection] + TRANSFER_SLACK_SECONDS <= latest[table.arrivalStop[connection]]
            ) {
                tripReachesTarget[trip] = true
            }
            if (!tripReachesTarget[trip] || !table.canBoard[connection]) continue
            val stop = table.departureStop[connection]
            if (departure <= latest[stop]) continue
            raiseLatest(stop, departure)
            footpaths.forEachFrom(stop) { neighbour, walk -> raiseLatest(neighbour, departure - walk) }
            bestOrigin = origins.maxOf { latest[it] }
        }
        return bestOrigin.takeIf { it != NOT_REACHABLE }
    }

    private fun raiseLatest(stop: Int, seconds: Int) {
        if (seconds > latest[stop]) latest[stop] = seconds
    }

    private fun relaxWalk(layer: Int, from: Int, to: Int, arrival: Int, walk: Int) {
        val index = at(layer, to)
        if (arrival < earliest[index]) {
            earliest[index] = arrival
            walkFrom[index] = from
            walkSeconds[index] = walk
            enterConnection[index] = NONE
            exitConnection[index] = NONE
        }
    }

    private fun resetForward() {
        earliest.fill(UNREACHED)
        enterConnection.fill(NONE)
        exitConnection.fill(NONE)
        walkFrom.fill(NONE)
        tripRides.fill(0)
        tripEnter.fill(NONE)
    }
}
