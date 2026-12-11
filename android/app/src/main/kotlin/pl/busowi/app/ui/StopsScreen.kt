package pl.busowi.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.busowi.app.R
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.Timetable
import pl.busowi.core.data.ScheduledDeparture
import pl.busowi.core.data.StopGroup
import pl.busowi.core.realtime.LiveBoard
import pl.busowi.core.realtime.LiveDeparture
import pl.busowi.core.realtime.LiveStatus
import java.time.Instant

@Composable
fun StopsScreen(timetable: Timetable, liveFeed: LiveFeed, favourites: Favourites, modifier: Modifier) {
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = selectedName?.let(timetable.search::group)
    if (selected != null) {
        BackHandler { selectedName = null }
        StopBoard(selected, timetable, liveFeed, favourites, onBack = { selectedName = null }, modifier = modifier)
    } else {
        StopFinder(timetable, favourites, onOpen = { selectedName = it.name }, modifier = modifier)
    }
}

@Composable
private fun StopFinder(timetable: Timetable, favourites: Favourites, onOpen: (StopGroup) -> Unit, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val favouriteNames by favourites.names.collectAsStateWithLifecycle()
    val results = remember(query, timetable) { timetable.search.search(query) }
    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.search_stops)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn {
            if (query.isBlank()) {
                item { SectionTitle(stringResource(R.string.favourites)) }
                val groups = favouriteNames.mapNotNull(timetable.search::group)
                if (groups.isEmpty()) item { HintText(stringResource(R.string.no_favourites)) }
                items(groups, key = { "fav-" + it.name }) { StopRow(it, onOpen) }
            } else {
                if (results.isEmpty()) item { HintText(stringResource(R.string.no_results)) }
                items(results, key = { it.name }) { StopRow(it, onOpen) }
            }
        }
    }
}

@Composable
private fun StopRow(group: StopGroup, onOpen: (StopGroup) -> Unit) {
    ListItem(
        headlineContent = { Text(group.name) },
        supportingContent = { Text(group.stops.joinToString(" · ") { it.code }) },
        modifier = Modifier.clickable { onOpen(group) },
    )
    HorizontalDivider()
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
fun HintText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StopBoard(
    group: StopGroup,
    timetable: Timetable,
    liveFeed: LiveFeed,
    favourites: Favourites,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    KeepLiveDataFresh(liveFeed)
    val liveState by liveFeed.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    val favouriteNames by favourites.names.collectAsStateWithLifecycle()
    val minute = now.epochSecond / 60
    val scheduled by produceState<List<ScheduledDeparture>?>(null, group, timetable, minute) {
        value = withContext(Dispatchers.IO) { timetable.repository.departures(group.stopIds, Instant.now()) }
    }
    val board = remember(scheduled, liveState, now) {
        scheduled?.let { LiveBoard.build(it, liveState.usableSnapshot(now), now) }
    }
    val codes = remember(group) { group.stops.associate { it.id to it.code } }
    val isFavourite = group.name in favouriteNames
    Column(modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                val backDescription = stringResource(R.string.back)
                IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = backDescription }) { Text("←") }
            },
            actions = {
                val description = stringResource(if (isFavourite) R.string.remove_favourite else R.string.add_favourite)
                IconButton(
                    onClick = { favourites.toggle(group.name) },
                    modifier = Modifier.semantics { contentDescription = description },
                ) { Text(if (isFavourite) "★" else "☆", style = MaterialTheme.typography.titleLarge) }
            },
        )
        LiveBanner(liveState, now)
        when {
            board == null -> HintText(stringResource(R.string.loading_data))
            board.isEmpty() -> HintText(stringResource(R.string.no_departures))
            else -> LazyColumn {
                items(board, key = { "${it.departure.tripId}-${it.departure.serviceDate}-${it.departure.stopId}" }) { departure ->
                    DepartureRow(departure, codes[departure.departure.stopId].orEmpty(), now)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun DepartureRow(departure: LiveDeparture, platform: String, now: Instant) {
    val canceled = departure.status == LiveStatus.Canceled
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RouteBadge(departure.departure.route)
        Column(Modifier.weight(1f)) {
            Text(
                departure.departure.headsign,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (canceled) TextDecoration.LineThrough else null,
            )
            Text(
                stringResource(R.string.platform, platform),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            val minutes = minutesUntil(departure.expected, now)
            Text(
                when {
                    minutes <= 0 -> stringResource(R.string.now_departing)
                    minutes < 60 -> stringResource(R.string.in_minutes, minutes)
                    else -> clock(departure.expected)
                },
                fontWeight = FontWeight.Bold,
                textDecoration = if (canceled) TextDecoration.LineThrough else null,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(clock(departure.scheduled), style = MaterialTheme.typography.labelMedium)
                StatusLabel(departure.status)
            }
        }
    }
}
