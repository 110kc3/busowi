package pl.busowi.core.routing

import pl.busowi.core.data.SqlRow
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.time.SECONDS_PER_DAY
import pl.busowi.core.time.secondsSinceServiceDayStart
import pl.busowi.core.time.serviceDayStart
import java.time.LocalDate

private const val NO_PICKUP = 1
private const val NO_DROP_OFF = 1
private const val LONGEST_OVERNIGHT_TRIP_SECONDS = 4 * 3600

class ConnectionTable(
    val serviceDate: LocalDate,
    val previousEveningSeconds: Int,
    val nextMorningSeconds: Int,
    val departureStop: IntArray,
    val arrivalStop: IntArray,
    val departureTime: IntArray,
    val arrivalTime: IntArray,
    val trip: IntArray,
    val departureSequence: IntArray,
    val arrivalSequence: IntArray,
    val canBoard: BooleanArray,
    val canAlight: BooleanArray,
    val tripIds: IntArray,
    val tripServiceDates: Array<LocalDate>,
) {
    val size: Int get() = departureTime.size
    val tripCount: Int get() = tripIds.size

    fun firstDepartingAtOrAfter(seconds: Int): Int {
        var low = 0
        var high = size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (departureTime[middle] < seconds) low = middle + 1 else high = middle
        }
        return low
    }

    companion object {
        fun load(
            repository: TimetableRepository,
            serviceDate: LocalDate,
            previousEveningSeconds: Int = 0,
            nextMorningSeconds: Int = 0,
        ): ConnectionTable {
            val builder = Builder(earliestDeparture = -previousEveningSeconds)
            val previousDay = serviceDate.minusDays(1)
            val firstTripStart = SECONDS_PER_DAY - previousEveningSeconds - LONGEST_OVERNIGHT_TRIP_SECONDS
            builder.collect(repository, previousDay, firstTripStart..Int.MAX_VALUE, shiftBetween(serviceDate, previousDay))
            builder.collect(repository, serviceDate, 0..Int.MAX_VALUE, shiftSeconds = 0)
            if (nextMorningSeconds > 0) {
                val nextDay = serviceDate.plusDays(1)
                builder.collect(repository, nextDay, 0 until nextMorningSeconds, shiftBetween(serviceDate, nextDay))
            }
            return builder.build(serviceDate, previousEveningSeconds, nextMorningSeconds)
        }

        private fun shiftBetween(serviceDate: LocalDate, otherDate: LocalDate): Int =
            secondsSinceServiceDayStart(serviceDate, serviceDayStart(otherDate))
    }

    private class Builder(private val earliestDeparture: Int) {
        val departureStop = IntList()
        val arrivalStop = IntList()
        val departureTime = IntList()
        val arrivalTime = IntList()
        val trip = IntList()
        val departureSequence = IntList()
        val arrivalSequence = IntList()
        val canBoard = ArrayList<Boolean>()
        val canAlight = ArrayList<Boolean>()
        val tripIds = IntList()
        val tripDates = ArrayList<LocalDate>()

        fun collect(repository: TimetableRepository, date: LocalDate, tripStarts: IntRange, shiftSeconds: Int) {
            var currentTrip = -1
            var denseTrip = -1
            var previous: StopTimeRow? = null
            repository.forEachStopTimeOn(date, tripStarts) { row ->
                val stopTime = StopTimeRow.from(row, shiftSeconds)
                if (stopTime.tripId != currentTrip) {
                    currentTrip = stopTime.tripId
                    denseTrip = tripIds.size
                    tripIds.add(stopTime.tripId)
                    tripDates.add(date)
                    previous = null
                }
                previous?.let { from -> add(from, stopTime, denseTrip) }
                previous = stopTime
            }
        }

        private fun add(from: StopTimeRow, to: StopTimeRow, denseTrip: Int) {
            if (from.departure < earliestDeparture) return
            departureStop.add(from.stop)
            arrivalStop.add(to.stop)
            departureTime.add(from.departure)
            arrivalTime.add(to.arrival)
            trip.add(denseTrip)
            departureSequence.add(from.sequence)
            arrivalSequence.add(to.sequence)
            canBoard.add(from.pickupType != NO_PICKUP)
            canAlight.add(to.dropOffType != NO_DROP_OFF)
        }

        fun build(serviceDate: LocalDate, previousEveningSeconds: Int, nextMorningSeconds: Int): ConnectionTable {
            val count = departureTime.size
            val keys = LongArray(count) { (departureTime[it].toLong() shl 32) or it.toLong() }
            keys.sort()
            val order = IntArray(count) { (keys[it] and 0xFFFFFFFFL).toInt() }
            return ConnectionTable(
                serviceDate = serviceDate,
                previousEveningSeconds = previousEveningSeconds,
                nextMorningSeconds = nextMorningSeconds,
                departureStop = departureStop.permuted(order),
                arrivalStop = arrivalStop.permuted(order),
                departureTime = departureTime.permuted(order),
                arrivalTime = arrivalTime.permuted(order),
                trip = trip.permuted(order),
                departureSequence = departureSequence.permuted(order),
                arrivalSequence = arrivalSequence.permuted(order),
                canBoard = BooleanArray(count) { canBoard[order[it]] },
                canAlight = BooleanArray(count) { canAlight[order[it]] },
                tripIds = tripIds.toArray(),
                tripServiceDates = tripDates.toTypedArray(),
            )
        }
    }

    private data class StopTimeRow(
        val tripId: Int,
        val sequence: Int,
        val stop: Int,
        val arrival: Int,
        val departure: Int,
        val pickupType: Int,
        val dropOffType: Int,
    ) {
        companion object {
            fun from(row: SqlRow, shift: Int) = StopTimeRow(
                tripId = row.int(0),
                sequence = row.int(1),
                stop = row.int(2),
                arrival = row.int(3) + shift,
                departure = row.int(4) + shift,
                pickupType = row.int(5),
                dropOffType = row.int(6),
            )
        }
    }
}

internal class IntList {
    private var values = IntArray(1024)
    var size = 0
        private set

    fun add(value: Int) {
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = value
    }

    operator fun get(index: Int): Int = values[index]

    fun toArray(): IntArray = values.copyOf(size)

    fun permuted(order: IntArray): IntArray = IntArray(order.size) { values[order[it]] }
}
