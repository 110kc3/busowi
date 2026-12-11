package pl.busowi.core.realtime

import java.time.Instant

data class StopTimeUpdate(
    val stopSequence: Int?,
    val arrivalDelay: Int?,
    val departureDelay: Int?,
    val skipped: Boolean,
    val noData: Boolean,
)

data class TripUpdate(
    val tripId: String,
    val canceled: Boolean,
    val tripDelay: Int?,
    val stopTimeUpdates: List<StopTimeUpdate>,
)

data class RealtimeSnapshot(val feedTimestamp: Instant, val trips: Map<String, TripUpdate>)

private const val TRIP_CANCELED = 3L
private const val TRIP_DELETED = 7L
private const val STOP_SKIPPED = 1L
private const val STOP_NO_DATA = 2L

object TripUpdatesParser {

    fun parse(bytes: ByteArray): RealtimeSnapshot {
        val feed = ProtoReader(bytes)
        var timestamp = 0L
        val trips = HashMap<String, TripUpdate>()
        while (feed.hasMore()) {
            val tag = feed.readTag()
            when (fieldNumber(tag)) {
                1 -> timestamp = parseHeaderTimestamp(feed.readMessage())
                2 -> parseEntity(feed.readMessage())?.let { trips[it.tripId] = it }
                else -> feed.skip(tag)
            }
        }
        return RealtimeSnapshot(Instant.ofEpochSecond(timestamp), trips)
    }

    private fun parseHeaderTimestamp(header: ProtoReader): Long {
        var timestamp = 0L
        while (header.hasMore()) {
            val tag = header.readTag()
            if (fieldNumber(tag) == 3) timestamp = header.readVarint() else header.skip(tag)
        }
        return timestamp
    }

    private fun parseEntity(entity: ProtoReader): TripUpdate? {
        var update: TripUpdate? = null
        var deleted = false
        while (entity.hasMore()) {
            val tag = entity.readTag()
            when (fieldNumber(tag)) {
                2 -> deleted = entity.readVarint() != 0L
                3 -> update = parseTripUpdate(entity.readMessage())
                else -> entity.skip(tag)
            }
        }
        return update.takeUnless { deleted || it?.tripId.isNullOrEmpty() }
    }

    private fun parseTripUpdate(message: ProtoReader): TripUpdate {
        var tripId = ""
        var canceled = false
        var tripDelay: Int? = null
        val stopTimeUpdates = ArrayList<StopTimeUpdate>()
        while (message.hasMore()) {
            val tag = message.readTag()
            when (fieldNumber(tag)) {
                1 -> {
                    val descriptor = parseTripDescriptor(message.readMessage())
                    tripId = descriptor.first
                    canceled = descriptor.second
                }
                2 -> stopTimeUpdates.add(parseStopTimeUpdate(message.readMessage()))
                5 -> tripDelay = message.readInt32()
                else -> message.skip(tag)
            }
        }
        return TripUpdate(tripId, canceled, tripDelay, stopTimeUpdates.sortedBy { it.stopSequence ?: Int.MAX_VALUE })
    }

    private fun parseTripDescriptor(message: ProtoReader): Pair<String, Boolean> {
        var tripId = ""
        var relationship = 0L
        while (message.hasMore()) {
            val tag = message.readTag()
            when (fieldNumber(tag)) {
                1 -> tripId = message.readString()
                4 -> relationship = message.readVarint()
                else -> message.skip(tag)
            }
        }
        return tripId to (relationship == TRIP_CANCELED || relationship == TRIP_DELETED)
    }

    private fun parseStopTimeUpdate(message: ProtoReader): StopTimeUpdate {
        var sequence: Int? = null
        var arrival: Int? = null
        var departure: Int? = null
        var relationship = 0L
        while (message.hasMore()) {
            val tag = message.readTag()
            when (fieldNumber(tag)) {
                1 -> sequence = message.readInt32()
                2 -> arrival = parseDelay(message.readMessage())
                3 -> departure = parseDelay(message.readMessage())
                5 -> relationship = message.readVarint()
                else -> message.skip(tag)
            }
        }
        return StopTimeUpdate(sequence, arrival, departure, relationship == STOP_SKIPPED, relationship == STOP_NO_DATA)
    }

    private fun parseDelay(event: ProtoReader): Int? {
        var delay: Int? = null
        while (event.hasMore()) {
            val tag = event.readTag()
            if (fieldNumber(tag) == 1) delay = event.readInt32() else event.skip(tag)
        }
        return delay
    }
}
