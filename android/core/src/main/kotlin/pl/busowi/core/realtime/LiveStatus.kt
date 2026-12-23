package pl.busowi.core.realtime

import pl.busowi.core.data.ScheduledDeparture
import pl.busowi.core.data.instant
import java.time.Duration
import java.time.Instant

sealed interface LiveStatus {
    data object Scheduled : LiveStatus
    data class Live(val delaySeconds: Int) : LiveStatus
    data object Canceled : LiveStatus
    data object Skipped : LiveStatus
    data object Departed : LiveStatus
}

object DelayResolver {

    fun statusAt(update: TripUpdate?, sequence: Int): LiveStatus {
        if (update == null) return LiveStatus.Scheduled
        if (update.canceled) return LiveStatus.Canceled
        val sequenced = update.stopTimeUpdates.filter { it.stopSequence != null }
        val exact = sequenced.firstOrNull { it.stopSequence == sequence }
        if (exact?.skipped == true) return LiveStatus.Skipped
        val governing = governingUpdate(sequenced, sequence)
        val delay = governing?.delaySeconds
        return when {
            delay != null -> LiveStatus.Live(delay)
            governing == null && sequenced.any { it.stopSequence!! > sequence && !it.noData && !it.skipped } -> LiveStatus.Departed
            update.tripDelay != null -> LiveStatus.Live(update.tripDelay)
            else -> LiveStatus.Scheduled
        }
    }

    fun delaySecondsAt(update: TripUpdate?, sequence: Int): Int? =
        update?.let { governingUpdate(it.stopTimeUpdates.filter { stop -> stop.stopSequence != null }, sequence)?.delaySeconds ?: it.tripDelay }

    private fun governingUpdate(sequenced: List<StopTimeUpdate>, sequence: Int): StopTimeUpdate? =
        sequenced.lastOrNull { it.stopSequence!! <= sequence && !it.noData && !it.skipped }

    private val StopTimeUpdate.delaySeconds: Int? get() = departureDelay ?: arrivalDelay
}

data class LiveDeparture(val departure: ScheduledDeparture, val status: LiveStatus) {
    val scheduled: Instant get() = departure.instant()
    val expected: Instant
        get() = when (status) {
            is LiveStatus.Live -> scheduled.plusSeconds(status.delaySeconds.toLong())
            else -> scheduled
        }
}

object LiveBoard {
    private val SCHEDULED_GRACE: Duration = Duration.ofMinutes(1)
    private val LIVE_GRACE: Duration = Duration.ofSeconds(30)

    fun build(
        departures: List<ScheduledDeparture>,
        snapshot: RealtimeSnapshot?,
        now: Instant,
        keepPast: Boolean = false,
    ): List<LiveDeparture> =
        departures
            .map { departure ->
                val update = departure.realtimeTripId?.let { snapshot?.trips?.get(it) }
                LiveDeparture(departure, if (snapshot == null) LiveStatus.Scheduled else DelayResolver.statusAt(update, departure.sequence))
            }
            .filter { keepPast || isUpcoming(it, now) }
            .sortedBy { if (keepPast) it.scheduled else it.expected }

    fun isUpcoming(departure: LiveDeparture, now: Instant): Boolean = when (departure.status) {
        LiveStatus.Departed -> false
        is LiveStatus.Live -> departure.expected >= now.minus(LIVE_GRACE)
        else -> departure.scheduled >= now.minus(SCHEDULED_GRACE)
    }
}
