package pl.busowi.core.realtime

import java.time.Instant

data class VehiclePosition(
    val vehicleId: String,
    val label: String?,
    val realtimeTripId: String?,
    val lat: Double,
    val lon: Double,
    val bearing: Float?,
    val timestamp: Instant?,
)

data class VehicleSnapshot(val feedTimestamp: Instant, val vehicles: List<VehiclePosition>)

object VehiclePositionsParser {

    fun parse(bytes: ByteArray): VehicleSnapshot {
        val feed = ProtoReader(bytes)
        var timestamp = 0L
        val vehicles = ArrayList<VehiclePosition>()
        while (feed.hasMore()) {
            val tag = feed.readTag()
            when (fieldNumber(tag)) {
                1 -> timestamp = headerTimestamp(feed.readMessage())
                2 -> entity(feed.readMessage())?.let(vehicles::add)
                else -> feed.skip(tag)
            }
        }
        return VehicleSnapshot(Instant.ofEpochSecond(timestamp), vehicles)
    }

    private fun headerTimestamp(header: ProtoReader): Long {
        var timestamp = 0L
        while (header.hasMore()) {
            val tag = header.readTag()
            if (fieldNumber(tag) == 3) timestamp = header.readVarint() else header.skip(tag)
        }
        return timestamp
    }

    private fun entity(entity: ProtoReader): VehiclePosition? {
        var vehicle: VehiclePosition? = null
        var deleted = false
        while (entity.hasMore()) {
            val tag = entity.readTag()
            when (fieldNumber(tag)) {
                2 -> deleted = entity.readVarint() != 0L
                4 -> vehicle = vehiclePosition(entity.readMessage())
                else -> entity.skip(tag)
            }
        }
        return vehicle?.takeUnless { deleted }
    }

    private fun vehiclePosition(message: ProtoReader): VehiclePosition? {
        var tripId: String? = null
        var lat: Double? = null
        var lon: Double? = null
        var bearing: Float? = null
        var timestamp: Long? = null
        var vehicleId = ""
        var label: String? = null
        while (message.hasMore()) {
            val tag = message.readTag()
            when (fieldNumber(tag)) {
                1 -> tripId = tripIdOf(message.readMessage())
                2 -> {
                    val position = message.readMessage()
                    while (position.hasMore()) {
                        val positionTag = position.readTag()
                        when (fieldNumber(positionTag)) {
                            1 -> lat = position.readFloat().toDouble()
                            2 -> lon = position.readFloat().toDouble()
                            3 -> bearing = position.readFloat()
                            else -> position.skip(positionTag)
                        }
                    }
                }
                5 -> timestamp = message.readVarint()
                8 -> {
                    val descriptor = message.readMessage()
                    while (descriptor.hasMore()) {
                        val descriptorTag = descriptor.readTag()
                        when (fieldNumber(descriptorTag)) {
                            1 -> vehicleId = descriptor.readString()
                            2 -> label = descriptor.readString()
                            else -> descriptor.skip(descriptorTag)
                        }
                    }
                }
                else -> message.skip(tag)
            }
        }
        if (lat == null || lon == null) return null
        return VehiclePosition(vehicleId, label, tripId, lat, lon, bearing, timestamp?.let(Instant::ofEpochSecond))
    }

    private fun tripIdOf(descriptor: ProtoReader): String? {
        var tripId: String? = null
        while (descriptor.hasMore()) {
            val tag = descriptor.readTag()
            if (fieldNumber(tag) == 1) tripId = descriptor.readString() else descriptor.skip(tag)
        }
        return tripId
    }
}
