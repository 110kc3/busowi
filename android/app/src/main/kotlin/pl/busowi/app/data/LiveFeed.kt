package pl.busowi.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.busowi.core.realtime.RealtimeClient
import pl.busowi.core.realtime.RealtimeSnapshot
import pl.busowi.core.realtime.isFresh
import java.time.Duration
import java.time.Instant

data class LiveState(
    val snapshot: RealtimeSnapshot? = null,
    val fetchedAt: Instant? = null,
    val failing: Boolean = false,
) {
    fun usableSnapshot(now: Instant): RealtimeSnapshot? = snapshot?.takeIf { isFresh(it, now) }
}

class LiveFeed(private val client: RealtimeClient) {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = mutableState

    suspend fun refreshIfOlderThan(maxAge: Duration) = mutex.withLock {
        val fetchedAt = mutableState.value.fetchedAt
        if (fetchedAt != null && Duration.between(fetchedAt, Instant.now()) < maxAge) return@withLock
        val result = withContext(Dispatchers.IO) { runCatching { client.fetch() } }
        result
            .onSuccess { snapshot -> mutableState.value = LiveState(snapshot, Instant.now(), failing = false) }
            .onFailure { mutableState.update { it.copy(failing = true) } }
    }
}
