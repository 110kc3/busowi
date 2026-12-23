package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.busowi.core.data.RouteStyle
import pl.busowi.core.data.ScheduledDeparture
import pl.busowi.core.data.TripKey
import pl.busowi.core.realtime.DelayResolver
import pl.busowi.core.realtime.LiveBoard
import pl.busowi.core.realtime.LiveStatus
import pl.busowi.core.realtime.RealtimeSnapshot
import pl.busowi.core.realtime.StopTimeUpdate
import pl.busowi.core.realtime.TripUpdate
import pl.busowi.core.realtime.TripUpdatesParser
import java.io.ByteArrayOutputStream
import java.time.Instant

class RealtimeTest {

    private class ProtoWriter {
        private val output = ByteArrayOutputStream()
        fun varint(field: Int, value: Long) = apply { tag(field, 0); rawVarint(value) }
        fun string(field: Int, value: String) = bytes(field, value.toByteArray())
        fun message(field: Int, body: ProtoWriter) = bytes(field, body.toByteArray())
        fun toByteArray(): ByteArray = output.toByteArray()
        private fun bytes(field: Int, value: ByteArray) = apply { tag(field, 2); rawVarint(value.size.toLong()); output.write(value) }
        private fun tag(field: Int, wire: Int) = rawVarint(((field shl 3) or wire).toLong())
        private fun rawVarint(value: Long) {
            var remaining = value
            while (true) {
                if (remaining and 0x7FL.inv() == 0L) { output.write(remaining.toInt()); return }
                output.write(((remaining and 0x7F) or 0x80).toInt())
                remaining = remaining ushr 7
            }
        }
    }

    private fun tripUpdate(tripId: String, sequence: Int, delay: Int, relationship: Long = 0) = ProtoWriter()
        .string(1, "entity-$tripId")
        .message(3, ProtoWriter()
            .message(1, ProtoWriter().string(1, tripId).varint(4, relationship))
            .message(2, ProtoWriter().varint(1, sequence.toLong()).message(2, ProtoWriter().varint(1, delay.toLong())))
            .string(3, "ignored vehicle"))

    @Test
    fun parsesTripUpdatesIncludingNegativeDelaysAndCancellations() {
        val feed = ProtoWriter()
            .message(1, ProtoWriter().string(1, "2.0").varint(3, 1_797_009_455))
            .message(2, tripUpdate("1_100", 15, 360))
            .message(2, tripUpdate("1_101", 3, -60))
            .message(2, tripUpdate("1_102", 0, 0, relationship = 3))
            .toByteArray()
        val snapshot = TripUpdatesParser.parse(feed)
        assertEquals(Instant.ofEpochSecond(1_797_009_455), snapshot.feedTimestamp)
        assertEquals(360, snapshot.trips.getValue("1_100").stopTimeUpdates.single().arrivalDelay)
        assertEquals(-60, snapshot.trips.getValue("1_101").stopTimeUpdates.single().arrivalDelay)
        assertTrue(snapshot.trips.getValue("1_102").canceled)
    }

    private fun update(vararg updates: StopTimeUpdate, canceled: Boolean = false) =
        TripUpdate("t", canceled, null, updates.toList())

    @Test
    fun propagatesDelaysDownstreamOnly() {
        val trip = update(StopTimeUpdate(5, 120, null, skipped = false, noData = false))
        assertEquals(LiveStatus.Live(120), DelayResolver.statusAt(trip, 5))
        assertEquals(LiveStatus.Live(120), DelayResolver.statusAt(trip, 9))
        assertEquals(LiveStatus.Departed, DelayResolver.statusAt(trip, 4))
    }

    @Test
    fun prefersDepartureDelayAndHandlesSkipsAndCancellations() {
        val trip = update(
            StopTimeUpdate(2, 60, 180, skipped = false, noData = false),
            StopTimeUpdate(4, null, null, skipped = true, noData = false),
        )
        assertEquals(LiveStatus.Live(180), DelayResolver.statusAt(trip, 3))
        assertEquals(LiveStatus.Skipped, DelayResolver.statusAt(trip, 4))
        assertEquals(LiveStatus.Canceled, DelayResolver.statusAt(update(canceled = true), 1))
        assertEquals(LiveStatus.Scheduled, DelayResolver.statusAt(null, 1))
    }

    private fun departure(realtimeId: String?, minute: Int, sequence: Int = 3) = ScheduledDeparture(
        tripId = minute,
        tripKey = TripKey("r1", "1/$minute", 8 * 3600, "X"),
        route = RouteStyle("1", 3, "", ""),
        headsign = "X",
        stopId = 0,
        sequence = sequence,
        serviceDate = Fixtures.MONDAY,
        departureSeconds = 8 * 3600 + minute * 60,
        realtimeTripId = realtimeId,
    )

    @Test
    fun liveBoardSortsByExpectedTimeAndDropsDepartedBuses() {
        val snapshot = RealtimeSnapshot(Fixtures.at(8, 0), mapOf(
            "late" to update(StopTimeUpdate(1, 600, null, skipped = false, noData = false)),
            "gone" to update(StopTimeUpdate(9, 0, null, skipped = false, noData = false)),
        ))
        val board = LiveBoard.build(
            listOf(departure("late", 0), departure(null, 5), departure("gone", 7), departure(null, -5)),
            snapshot,
            Fixtures.at(8, 1),
        )
        assertEquals(listOf(5, 0), board.map { it.departure.tripId })
        assertEquals(Fixtures.at(8, 10), board.last().expected)
    }
}
