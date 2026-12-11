package pl.busowi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.busowi.app.R
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.Timetable
import pl.busowi.core.data.TripDetails
import pl.busowi.core.realtime.LiveStatus
import pl.busowi.core.realtime.LiveTrip
import pl.busowi.core.realtime.LiveTripStop

@Composable
fun TripScreen(screen: Screen.Trip, timetable: Timetable, liveFeed: LiveFeed, navigator: Navigator, modifier: Modifier) {
    KeepLiveDataFresh(liveFeed)
    val liveState by liveFeed.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    val details by produceState<TripDetails?>(null, screen, timetable) {
        value = withContext(Dispatchers.IO) { timetable.repository.tripDetails(screen.tripId, screen.serviceDate) }
    }
    val trip = details
    Column(modifier.fillMaxSize()) {
        BackTopBar(
            title = {
                if (trip != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.clickable { navigator.push(Screen.Line(trip.routeId)) },
                    ) {
                        RouteBadge(trip.route, large = true)
                        TitleText("→ ${trip.headsign}")
                    }
                }
            },
            navigator = navigator,
        ) {
            if (trip != null) {
                ActionIcon(Icons.Filled.Map, stringResource(R.string.show_on_map)) {
                    navigator.push(Screen.TripMap(trip.tripId, trip.serviceDate))
                }
                ActionIcon(Icons.Filled.Route, stringResource(R.string.show_line)) { navigator.push(Screen.Line(trip.routeId)) }
            }
        }
        LiveBanner(liveState, now)
        if (trip == null) {
            HintText(stringResource(R.string.loading_data))
            return@Column
        }
        val stops = remember(trip, liveState, now) { LiveTrip.build(trip, liveState.usableSnapshot(now), now) }
        val nextIndex = remember(stops) { LiveTrip.nextStopIndex(stops) }
        val highlightIndex = stops.indexOfFirst { it.stop.sequence == screen.highlightSequence }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "${longDate(trip.serviceDate)} · ${stringResource(R.string.trip_stops, stops.size)}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            nextIndex?.let { stops[it].status }?.takeIf { it is LiveStatus.Live || it == LiveStatus.Canceled }?.let { StatusLabel(it) }
        }
        val listState = rememberLazyListState()
        var scrolled by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(stops.isNotEmpty()) {
            if (!scrolled && stops.isNotEmpty()) {
                val target = listOf(highlightIndex, nextIndex ?: -1).firstOrNull { it >= 0 } ?: 0
                listState.scrollToItem((target - 2).coerceAtLeast(0))
                scrolled = true
            }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(stops, key = { _, stop -> stop.stop.sequence }) { index, stop ->
                TripStopRow(
                    stop = stop,
                    isFirst = index == 0,
                    isLast = index == stops.lastIndex,
                    highlighted = index == highlightIndex,
                    isNext = index == nextIndex,
                    onOpenStop = { navigator.push(Screen.StopBoard(stop.stop.stop.name)) },
                )
            }
        }
    }
}

@Composable
private fun TripStopRow(
    stop: LiveTripStop,
    isFirst: Boolean,
    isLast: Boolean,
    highlighted: Boolean,
    isNext: Boolean,
    onOpenStop: () -> Unit,
) {
    val lineColor = if (stop.passed) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary
    val background = if (highlighted) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .clickable(onClick = onOpenStop)
            .height(60.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.widthIn(min = 52.dp), horizontalAlignment = Alignment.End) {
            val delayed = stop.expectedDeparture != stop.scheduledDeparture
            Text(
                clock(stop.scheduledDeparture),
                style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (delayed) TextDecoration.LineThrough else null,
                modifier = Modifier.alpha(if (stop.passed) 0.5f else 1f),
            )
            if (delayed) Text(clock(stop.expectedDeparture), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        }
        Box(Modifier.width(16.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(4.dp).weight(1f).background(if (isFirst) Color.Transparent else lineColor))
                Box(Modifier.width(4.dp).weight(1f).background(if (isLast) Color.Transparent else lineColor))
            }
            Box(
                Modifier
                    .size(if (isNext || highlighted) 14.dp else 10.dp)
                    .background(if (isNext) MaterialTheme.colorScheme.tertiary else lineColor, CircleShape),
            )
        }
        Column(Modifier.weight(1f).alpha(if (stop.passed) 0.5f else 1f)) {
            Text(
                stop.stop.stop.name,
                fontWeight = if (highlighted || isNext) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.platform, stop.stop.stop.code),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isNext) Text(
                    stringResource(R.string.next_stop),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (!stop.passed && stop.status != LiveStatus.Departed && stop.status != LiveStatus.Scheduled) StatusLabel(stop.status)
    }
}
