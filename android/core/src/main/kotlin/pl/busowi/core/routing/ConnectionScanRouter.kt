package pl.busowi.core.routing

private const val UNREACHED = Int.MAX_VALUE
private const val NONE = -1
private const val MAX_LEGS = 16

const val TRANSFER_SLACK_SECONDS = 60

sealed interface RawLeg {
    data class Ride(val enterConnection: Int, val exitConnection: Int) : RawLeg
    data class Walk(val fromStop: Int, val toStop: Int, val seconds: Int) : RawLeg
}

data class RawJourney(val legs: List<RawLeg>, val arrivalSeconds: Int)

class ConnectionScanRouter(private val table: ConnectionTable, private val footpaths: Footpaths, stopCount: Int) {
    private val earliest = IntArray(stopCount)
    private val enterConnection = IntArray(stopCount)
    private val exitConnection = IntArray(stopCount)
    private val walkFrom = IntArray(stopCount)
    private val walkSeconds = IntArray(stopCount)
    private val boardedAt = IntArray(table.tripCount)

    fun earliestArrival(origins: Set<Int>, targets: Set<Int>, departureSeconds: Int): RawJourney? {
        if (origins.any { it in targets }) return null
        reset()
        origins.forEach { origin -> earliest[origin] = departureSeconds }
        origins.forEach { origin ->
            footpaths.forEachFrom(origin) { neighbour, walk ->
                if (neighbour !in origins) relaxWalk(origin, neighbour, departureSeconds + walk, walk)
            }
        }
        val walkingTarget = targets.minByOrNull { earliest[it] }?.takeIf { earliest[it] != UNREACHED }
        var bestArrival = walkingTarget?.let { earliest[it] } ?: UNREACHED
        var bestTarget = walkingTarget ?: NONE
        var bestExit = NONE
        var bestWalkFrom = walkingTarget?.let { walkFrom[it] } ?: NONE
        var bestWalkSeconds = walkingTarget?.let { walkSeconds[it] } ?: 0

        for (connection in table.firstDepartingAtOrAfter(departureSeconds) until table.size) {
            if (table.departureTime[connection] > bestArrival) break
            val trip = table.trip[connection]
            if (boardedAt[trip] == NONE) {
                if (!table.canBoard[connection] || earliest[table.departureStop[connection]] > table.departureTime[connection]) continue
                boardedAt[trip] = connection
            }
            if (!table.canAlight[connection]) continue
            val stop = table.arrivalStop[connection]
            val arrival = table.arrivalTime[connection]
            if (stop in targets && arrival < bestArrival) {
                bestArrival = arrival
                bestTarget = stop
                bestExit = connection
                bestWalkFrom = NONE
            }
            val readyToTransfer = arrival + TRANSFER_SLACK_SECONDS
            if (readyToTransfer < earliest[stop]) {
                earliest[stop] = readyToTransfer
                enterConnection[stop] = boardedAt[trip]
                exitConnection[stop] = connection
                walkFrom[stop] = NONE
                footpaths.forEachFrom(stop) { neighbour, walk ->
                    relaxWalk(stop, neighbour, readyToTransfer + walk, walk)
                    if (neighbour in targets && arrival + walk < bestArrival) {
                        bestArrival = arrival + walk
                        bestTarget = neighbour
                        bestExit = connection
                        bestWalkFrom = stop
                        bestWalkSeconds = walk
                    }
                }
            }
        }
        if (bestTarget == NONE) return null
        val legs = ArrayList<RawLeg>()
        if (bestWalkFrom != NONE) legs.add(RawLeg.Walk(bestWalkFrom, bestTarget, bestWalkSeconds))
        var stop = if (bestWalkFrom != NONE) bestWalkFrom else bestTarget
        if (bestExit != NONE) {
            val enter = boardedAt[table.trip[bestExit]]
            legs.add(RawLeg.Ride(enter, bestExit))
            stop = table.departureStop[enter]
        }
        while (stop !in origins) {
            if (legs.size >= MAX_LEGS) return null
            when {
                walkFrom[stop] != NONE -> {
                    legs.add(RawLeg.Walk(walkFrom[stop], stop, walkSeconds[stop]))
                    stop = walkFrom[stop]
                }
                exitConnection[stop] != NONE -> {
                    legs.add(RawLeg.Ride(enterConnection[stop], exitConnection[stop]))
                    stop = table.departureStop[enterConnection[stop]]
                }
                else -> return null
            }
        }
        return RawJourney(legs.reversed(), bestArrival)
    }

    private fun relaxWalk(from: Int, to: Int, arrival: Int, walk: Int) {
        if (arrival < earliest[to]) {
            earliest[to] = arrival
            walkFrom[to] = from
            walkSeconds[to] = walk
            enterConnection[to] = NONE
            exitConnection[to] = NONE
        }
    }

    private fun reset() {
        earliest.fill(UNREACHED)
        enterConnection.fill(NONE)
        exitConnection.fill(NONE)
        walkFrom.fill(NONE)
        boardedAt.fill(NONE)
    }
}
