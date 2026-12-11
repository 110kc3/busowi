package pl.busowi.core.realtime

import java.net.HttpURLConnection
import java.net.URI
import java.time.Duration
import java.time.Instant

const val TRIP_UPDATES_URL = "https://gtfsrt.transportgzm.pl:5443/gtfsrt/gzm/tripUpdates"
const val VEHICLE_POSITIONS_URL = "https://gtfsrt.transportgzm.pl:5443/gtfsrt/gzm/vehiclePositions"

class RealtimeClient(
    private val url: String = TRIP_UPDATES_URL,
    private val timeout: Duration = Duration.ofSeconds(10),
    private val fetchBytes: (String, Duration) -> ByteArray = ::httpGet,
) {
    fun fetch(): RealtimeSnapshot = TripUpdatesParser.parse(fetchBytes(url, timeout))
}

class VehicleClient(
    private val url: String = VEHICLE_POSITIONS_URL,
    private val timeout: Duration = Duration.ofSeconds(10),
    private val fetchBytes: (String, Duration) -> ByteArray = ::httpGet,
) {
    fun fetch(): VehicleSnapshot = VehiclePositionsParser.parse(fetchBytes(url, timeout))
}

fun isFresh(snapshot: RealtimeSnapshot?, now: Instant, maxAge: Duration = Duration.ofMinutes(3)): Boolean =
    snapshot != null && Duration.between(snapshot.feedTimestamp, now) <= maxAge

private fun httpGet(url: String, timeout: Duration): ByteArray {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = timeout.toMillis().toInt()
    connection.readTimeout = timeout.toMillis().toInt()
    connection.setRequestProperty("User-Agent", "busowi-app")
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw java.io.IOException("HTTP ${connection.responseCode} from $url")
        }
        return connection.inputStream.use { it.readBytes() }
    } finally {
        connection.disconnect()
    }
}
