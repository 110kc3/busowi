package pl.busowi.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import pl.busowi.app.R
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.LiveState
import java.time.Duration
import java.time.Instant

private val POLL_INTERVAL: Duration = Duration.ofSeconds(20)
private val MIN_FETCH_AGE: Duration = Duration.ofSeconds(15)

@Composable
fun KeepLiveDataFresh(feed: LiveFeed) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(feed, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                feed.refreshIfOlderThan(MIN_FETCH_AGE)
                delay(POLL_INTERVAL.toMillis())
            }
        }
    }
}

@Composable
fun rememberNow(tick: Duration = Duration.ofSeconds(5)): State<Instant> =
    produceState(Instant.now()) {
        while (isActive) {
            delay(tick.toMillis())
            value = Instant.now()
        }
    }

@Composable
fun LiveBanner(state: LiveState, now: Instant) {
    val usable = state.usableSnapshot(now)
    val (text, container) = when {
        usable != null -> stringResource(
            R.string.live_updated,
            Duration.between(state.fetchedAt ?: now, now).seconds.toInt().coerceAtLeast(0),
        ) to MaterialTheme.colorScheme.primaryContainer
        state.fetchedAt == null && !state.failing -> stringResource(R.string.live_connecting) to MaterialTheme.colorScheme.surfaceVariant
        else -> stringResource(R.string.live_unavailable) to MaterialTheme.colorScheme.errorContainer
    }
    Surface(color = container, modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    }
}
