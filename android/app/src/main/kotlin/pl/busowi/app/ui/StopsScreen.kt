package pl.busowi.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import java.time.Duration
import java.time.Instant

private val BOARD_WINDOW: Duration = Duration.ofHours(3)
private val BOARD_GRACE: Duration = Duration.ofMinutes(15)
private const val EARLIER_STEP_MINUTES = 60

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StopFinder(timetable: Timetable, favourites: Favourites, navigator: Navigator, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val favouriteNames by favourites.names.collectAsStateWithLifecycle()
    val stops = remember(query, timetable) { timetable.search.search(query) }
    val lines = remember(query, timetable) { timetable.lines.search(query, limit = 24) }
    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.search_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn {
            if (query.isBlank()) {
                item {
                    ListItem(
                        headlineContent = { Text("📍 " + stringResource(R.string.nearby_stops)) },
                        modifier = Modifier.clickable { navigator.push(Screen.Nearby) },
                    )
                    HorizontalDivider()
                }
                item { SectionTitle(stringResource(R.string.favourites)) }
                val groups = favouriteNames.mapNotNull(timetable.search::group)
                if (groups.isEmpty()) item { HintText(stringResource(R.string.no_favourites)) }
                items(groups, key = { "fav-" + it.name }) { StopRow(it, navigator) }
            } else {
                if (lines.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.lines)) }
                    item {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            lines.forEach { route ->
                                RouteBadge(route.style, Modifier.clickable { navigator.push(Screen.Line(route.id)) })
                            }
                        }
                    }
                    item { SectionTitle(stringResource(R.string.stops)) }
                }
                if (stops.isEmpty()) item { HintText(stringResource(R.string.no_results)) }
                items(stops, key = { it.name }) { StopRow(it, navigator) }
            }
        }
    }
}

@Composable
fun StopRow(group: StopGroup, navigator: Navigator, trailing: String? = null) {
    ListItem(
        headlineContent = { Text(group.name) },
        supportingContent = { Text(group.stops.joinToString(" · ") { it.code }) },
        trailingContent = if (trailing != null) { { Text(trailing) } } else null,
        modifier = Modifier.clickable { navigator.push(Screen.StopBoard(group.name)) },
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

@Composable
fun StopBoard(
    name: String,
    timetable: Timetable,
    liveFeed: LiveFeed,
    favourites: Favourites,
    navigator: Navigator,
    modifier: Modifier,
) {
    val group = remember(name, timetable) { timetable.search.group(name) }
    if (group == null) {
        Column(modifier) {
            BackTopBar({ TitleText(name) }, navigator)
            HintText(stringResource(R.string.no_results))
        }
        return
    }
    KeepLiveDataFresh(liveFeed)
    val context = LocalContext.current
    val liveState by liveFeed.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    val favouriteNames by favourites.names.collectAsStateWithLifecycle()
    var anchorSeconds by rememberSaveable { mutableStateOf<Long?>(null) }
    var earlierMinutes by rememberSaveable { mutableIntStateOf(0) }
    var extraWindows by rememberSaveable { mutableIntStateOf(0) }
    var routeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val anchor = anchorSeconds?.let(Instant::ofEpochSecond)
    val minute = if (anchor == null) now.epochSecond / 60 else 0L
    val scheduled by produceState<List<ScheduledDeparture>?>(null, group, timetable, anchorSeconds, earlierMinutes, extraWindows, minute) {
        val base = anchor ?: Instant.now()
        val start = base.minus(if (anchor == null) BOARD_GRACE else Duration.ZERO).minusSeconds(earlierMinutes * 60L)
        val end = base.plus(BOARD_WINDOW.multipliedBy(extraWindows + 1L))
        value = withContext(Dispatchers.IO) { timetable.repository.departuresBetween(group.stopIds, start, end) }
    }
    val keepPast = earlierMinutes > 0 || anchor != null
    val board = remember(scheduled, liveState, now, keepPast) {
        scheduled?.let { LiveBoard.build(it, liveState.usableSnapshot(now), now, keepPast) }
    }
    val routes = remember(board) { board.orEmpty().map { it.departure.route }.distinctBy { it.shortName }.sortedBy { it.shortName.length * 1000 + (it.shortName.filter(Char::isDigit).toIntOrNull() ?: 999) } }
    val visible = board?.filter { routeFilter == null || it.departure.route.shortName == routeFilter }
    val codes = remember(group) { group.stops.associate { it.id to it.code } }
    val isFavourite = group.name in favouriteNames
    Column(modifier.fillMaxSize()) {
        BackTopBar({ TitleText(group.name) }, navigator) {
            GlyphButton("🗺", stringResource(R.string.open_in_maps)) { openInMaps(context, group.stops.first()) }
            GlyphButton(
                if (isFavourite) "★" else "☆",
                stringResource(if (isFavourite) R.string.remove_favourite else R.string.add_favourite),
            ) { favourites.toggle(group.name) }
        }
        LiveBanner(liveState, now)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DateTimeChip(anchor) { chosen ->
                anchorSeconds = chosen?.epochSecond
                earlierMinutes = 0
                extraWindows = 0
            }
            if (routes.size > 1) {
                FilterChip(selected = routeFilter == null, onClick = { routeFilter = null }, label = { Text(stringResource(R.string.all_lines)) })
                routes.forEach { route ->
                    FilterChip(
                        selected = routeFilter == route.shortName,
                        onClick = { routeFilter = if (routeFilter == route.shortName) null else route.shortName },
                        label = { Text(route.shortName) },
                    )
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                OutlinedButton(
                    onClick = { earlierMinutes += EARLIER_STEP_MINUTES },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) { Text("↑ " + stringResource(R.string.earlier)) }
            }
            when {
                visible == null -> item { HintText(stringResource(R.string.loading_data)) }
                visible.isEmpty() -> item { HintText(stringResource(R.string.no_departures_range)) }
                else -> items(visible, key = { "${it.departure.tripId}-${it.departure.serviceDate}-${it.departure.stopId}" }) { departure ->
                    DepartureRow(
                        departure = departure,
                        platform = codes[departure.departure.stopId].orEmpty(),
                        now = now,
                        countdown = anchor == null,
                        past = !LiveBoard.isUpcoming(departure, now),
                    ) {
                        navigator.push(Screen.Trip(departure.departure.tripId, departure.departure.serviceDate, departure.departure.sequence))
                    }
                    HorizontalDivider()
                }
            }
            item {
                OutlinedButton(
                    onClick = { extraWindows += 1 },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) { Text("↓ " + stringResource(R.string.later)) }
            }
        }
    }
}

@Composable
private fun DepartureRow(
    departure: LiveDeparture,
    platform: String,
    now: Instant,
    countdown: Boolean,
    past: Boolean,
    onClick: () -> Unit,
) {
    val canceled = departure.status == LiveStatus.Canceled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .alpha(if (past) 0.45f else 1f)
            .padding(horizontal = 16.dp, vertical = 10.dp),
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
                    past -> clock(departure.expected)
                    countdown && minutes <= 0 -> stringResource(R.string.now_departing)
                    countdown && minutes < 60 -> stringResource(R.string.in_minutes, minutes)
                    else -> clock(departure.expected)
                },
                fontWeight = FontWeight.Bold,
                textDecoration = if (canceled) TextDecoration.LineThrough else null,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(clock(departure.scheduled), style = MaterialTheme.typography.labelMedium)
                if (past && departure.status !is LiveStatus.Live) {
                    Text(stringResource(R.string.departed), style = MaterialTheme.typography.labelMedium)
                } else {
                    StatusLabel(departure.status)
                }
            }
        }
    }
}
