package pl.busowi.core.realtime

import pl.busowi.core.data.TripDetails
import pl.busowi.core.data.TripStop
import pl.busowi.core.time.instantOf
import java.time.Duration
import java.time.Instant

data class LiveTripStop(
    val stop: TripStop,
    val status: LiveStatus,
    val scheduledArrival: Instant,
    val scheduledDeparture: Instant,
    val expectedDeparture: Instant,
    val passed: Boolean,
)

object LiveTrip {
    private val PASSED_GRACE: Duration = Duration.ofSeconds(30)

    fun build(details: TripDetails, snapshot: RealtimeSnapshot?, now: Instant): List<LiveTripStop> {
        val update = details.realtimeTripId?.let { snapshot?.trips?.get(it) }
        val stops = details.stops.map { stop ->
            val status = if (snapshot == null) LiveStatus.Scheduled else DelayResolver.statusAt(update, stop.sequence)
            val scheduledDeparture = instantOf(details.serviceDate, stop.departureSeconds)
            val expected = when (status) {
                is LiveStatus.Live -> scheduledDeparture.plusSeconds(status.delaySeconds.toLong())
                LiveStatus.Skipped -> scheduledDeparture.plusSeconds((DelayResolver.delaySecondsAt(update, stop.sequence) ?: 0).toLong())
                else -> scheduledDeparture
            }
            LiveTripStop(
                stop = stop,
                status = status,
                scheduledArrival = instantOf(details.serviceDate, stop.arrivalSeconds),
                scheduledDeparture = scheduledDeparture,
                expectedDeparture = expected,
                passed = status == LiveStatus.Departed || expected < now.minus(PASSED_GRACE),
            )
        }
        val lastPassed = stops.indexOfLast { it.passed }
        return stops.mapIndexed { index, stop -> if (index <= lastPassed && !stop.passed) stop.copy(passed = true) else stop }
    }

    fun nextStopIndex(stops: List<LiveTripStop>): Int? =
        stops.indexOfFirst { !it.passed && it.status != LiveStatus.Skipped }.takeIf { it >= 0 && stops.any { stop -> stop.passed } }
}
