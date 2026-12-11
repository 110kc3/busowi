package pl.busowi.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.busowi.core.data.VehicleTrip
import pl.busowi.core.realtime.VehicleClient
import pl.busowi.core.realtime.VehiclePosition
import pl.busowi.core.time.serviceDateAt
import java.time.Duration
import java.time.Instant

data class LiveVehicle(val position: VehiclePosition, val trip: VehicleTrip?)

data class VehicleState(
    val vehicles: List<LiveVehicle> = emptyList(),
    val fetchedAt: Instant? = null,
    val failing: Boolean = false,
)

class VehicleFeed(private val client: VehicleClient) {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(VehicleState())
    val state: StateFlow<VehicleState> = mutableState

    suspend fun refreshIfOlderThan(maxAge: Duration, timetable: Timetable) = mutex.withLock {
        val fetchedAt = mutableState.value.fetchedAt
        if (fetchedAt != null && Duration.between(fetchedAt, Instant.now()) < maxAge) return@withLock
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val snapshot = client.fetch()
                val today = serviceDateAt(Instant.now())
                val trips = timetable.repository.vehicleTrips(
                    snapshot.vehicles.mapNotNull { it.realtimeTripId },
                    listOf(today, today.minusDays(1)),
                )
                snapshot.vehicles.map { LiveVehicle(it, it.realtimeTripId?.let(trips::get)) }
            }
        }
        result
            .onSuccess { vehicles -> mutableState.value = VehicleState(vehicles, Instant.now(), failing = false) }
            .onFailure { mutableState.update { it.copy(failing = true) } }
    }
}
