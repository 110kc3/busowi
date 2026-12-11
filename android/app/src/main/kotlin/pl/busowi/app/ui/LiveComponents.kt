package pl.busowi.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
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
    val connecting = state.fetchedAt == null && !state.failing
    val text = when {
        usable != null -> stringResource(
            R.string.live_updated,
            Duration.between(state.fetchedAt ?: now, now).seconds.toInt().coerceAtLeast(0),
        )
        connecting -> stringResource(R.string.live_connecting)
        else -> stringResource(R.string.live_unavailable)
    }
    val container = if (usable == null && !connecting) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer
    val content = if (usable == null && !connecting) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(color = container, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                usable != null -> LiveDot()
                connecting -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                else -> Icon(Icons.Filled.CloudOff, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, color = content)
        }
    }
}
